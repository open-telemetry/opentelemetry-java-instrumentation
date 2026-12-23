// Common setup for manual instrumentation of libraries and javaagent instrumentation.

import io.opentelemetry.instrumentation.gradle.BaselineDependencyReport
import io.opentelemetry.instrumentation.gradle.OtelPropsExtension
import io.opentelemetry.instrumentation.gradle.TestDependencyBaseline
import io.opentelemetry.instrumentation.gradle.fixedCoordinate
import io.opentelemetry.javaagent.muzzle.AcceptableVersions
import org.eclipse.aether.util.version.GenericVersionScheme
import org.gradle.api.artifacts.component.ModuleComponentIdentifier

plugins {
  `java-library`
  id("otel.dsl-conventions")
}

val otelProps = the<OtelPropsExtension>()
val testDependencyBaseline = extensions.create<TestDependencyBaseline>("testDependencyBaseline")
testDependencyBaseline.suite.convention("test")

/**
 * We define three dependency configurations to use when adding dependencies to libraries being
 * instrumented.
 *
 * - library: A dependency on the instrumented library. Results in the dependency being added to
 *     compileOnly and testImplementation. If the build is run with -PtestLatestDeps=true, the
 *     version when added to testImplementation will be overridden by `+`, the latest version
 *     possible, but never below the declared library version. For simple libraries without
 *     different behavior between versions, it is possible to have a single dependency on library
 *     only.
 *
 * - testLibrary: A dependency on a library for testing. This will usually be used to either
 *     a) use a different version of the library for compilation and testing and b) to add a helper
 *     that is only required for tests (e.g., library-testing artifact). The dependency will be
 *     added to testImplementation and will have a version of `+` when testing latest deps as
 *     described above.
 *
 * - latestDepTestLibrary: A dependency on a library for testing when testing of latest dependency
 *   version is enabled. This dependency will be added to testImplementation only if
 *   -PtestLatestDeps=true. Its version overrides the `latest.release` from library/testLibrary
 *   via resolutionStrategy.eachDependency (which takes highest precedence in Gradle). Use this
 *   to restrict the latest version to a specific range, e.g. `2.+` to stay on major version 2.
 */

val resolveLatestDeps = gradle.startParameter.projectProperties["resolveLatestDeps"] == "true"
val pinLatestDeps = otelProps.testLatestDeps && !resolveLatestDeps

fun getPinnedVersions(): Map<String, String> {
  if (!pinLatestDeps) return emptyMap()
  val key = "latestDepPinnedVersions"
  if (!rootProject.extra.has(key)) {
    val file = rootProject.file(".github/config/latest-dep-versions.json")
    if (!file.exists()) {
      throw GradleException("Pinned latest-dep versions file is missing: $file.")
    }
    @Suppress("UNCHECKED_CAST")
    rootProject.extra[key] = groovy.json.JsonSlurper().parse(file) as Map<String, String>
  }
  @Suppress("UNCHECKED_CAST")
  return rootProject.extra[key] as Map<String, String>
}

fun lookupPinnedVersion(group: String?, name: String, version: String?): String? {
  if (!pinLatestDeps || group == null) return null
  val pinned = getPinnedVersions()
  val key = if (version == "latest.release") {
    "$group:$name#+"
  } else if (version != null && version.contains("+")) {
    "$group:$name#$version"
  } else {
    return null
  }
  return pinned[key] ?: throw GradleException(
    "Pinned version missing for key \"$key\". " +
      "Run ./gradlew resolveLatestDepVersions -PtestLatestDeps=true -PresolveLatestDeps=true " +
      "to regenerate .github/config/latest-dep-versions.json"
  )
}

val versionScheme = GenericVersionScheme()

// Pinned latest-dep versions resolve "latest" to the latest stable release, which can be lower
// than a module's declared test baseline when the newer supported line only has pre-releases.
// This currently affects ActiveJ: the instrumentation supports 6.0-rc2 and later, but there
// are no stable 6.x releases yet, so latest stable is still 5.5.
fun pinnedVersionAtLeastDeclared(pinnedVersion: String?, declaredVersion: String?): String? {
  if (pinnedVersion == null || declaredVersion == null || declaredVersion == "latest.release" ||
    declaredVersion.contains("+") ||
    declaredVersion.startsWith("[") ||
    declaredVersion.startsWith("(")) {
    return pinnedVersion
  }
  return try {
    if (versionScheme.parseVersion(declaredVersion) > versionScheme.parseVersion(pinnedVersion)) {
      declaredVersion
    } else {
      pinnedVersion
    }
  } catch (e: RuntimeException) {
    pinnedVersion
  }
}

@CacheableRule
abstract class TestLatestDepsRule : ComponentMetadataRule {
  override fun execute(context: ComponentMetadataContext) {
    if (!AcceptableVersions.isStable(context.details.id.version)) {
      context.details.status = "milestone"
    }
  }
}

configurations {
  val library = configurations.create("library") {
    isCanBeResolved = false
    isCanBeConsumed = false
  }
  val testLibrary = configurations.create("testLibrary") {
    isCanBeResolved = false
    isCanBeConsumed = false
  }
  val latestDepTestLibrary = configurations.create("latestDepTestLibrary") {
    isCanBeResolved = false
    isCanBeConsumed = false
  }

  val testImplementation = configurations.getByName("testImplementation")

  // Collect latestDepTestLibrary overrides so we can apply them via resolutionStrategy.
  // This map is populated during configuration and read during resolution.
  val latestDepTestLibraryOverrides = mutableMapOf<String, String>()

  listOf(library, testLibrary).forEach { configuration ->
    // We use whenObjectAdded and copy into the real configurations instead of extension to allow
    // mutating the version for latest dep tests.
    configuration.dependencies.whenObjectAdded {
      val dep = copy()
      if (otelProps.testLatestDeps) {
        val extDep = this as ExternalDependency
        val pinnedVersion = lookupPinnedVersion(extDep.group, extDep.name, "latest.release")
        val resolvedVersion = pinnedVersionAtLeastDeclared(pinnedVersion, extDep.version)
        (dep as ExternalDependency).version {
          require(resolvedVersion ?: "latest.release")
        }
      }
      testImplementation.dependencies.add(dep)
    }
  }
  if (otelProps.testLatestDeps) {
    dependencies {
      components {
        all<TestLatestDepsRule>()
      }
    }

    // latestDepTestLibrary lets modules restrict the latest version to a specific range
    // (e.g. "3.+" to stay on major version 3). These constraints must beat the
    // require("latest.release") from library/testLibrary above.
    //
    // We can't use strictly() on the dependency itself because it conflicts with require()
    // from library/testLibrary (Gradle rejects conflicting strict/require constraints).
    // We can't use prefer() on library/testLibrary either because prefer() is too weak and
    // loses against the original library() version from compileOnly.
    //
    // Instead, we collect latestDepTestLibrary versions here and apply them via
    // resolutionStrategy.eachDependency below, which overrides all other constraints.
    latestDepTestLibrary.dependencies.whenObjectAdded {
      val dep = copy()
      val declaredVersion = dep.version
      if (declaredVersion != null) {
        val extDep = this as ExternalDependency
        val pinnedVersion = lookupPinnedVersion(extDep.group, extDep.name, declaredVersion)
        val resolvedVersion = pinnedVersion ?: declaredVersion
        // Record the override; the actual version forcing happens in eachDependency below.
        // We use require() here (not strictly()) because strictly() would conflict with
        // the require() from library/testLibrary for the same artifact. The eachDependency
        // callback enforces the final version regardless.
        latestDepTestLibraryOverrides["${extDep.group}:${extDep.name}"] = resolvedVersion
        (dep as ExternalDependency).version {
          require(resolvedVersion)
        }
      }
      testImplementation.dependencies.add(dep)
    }
  }
  named("compileOnly") {
    extendsFrom(library)
  }

  // Apply version overrides via resolutionStrategy which takes highest precedence.
  // This handles two cases:
  // 1. latestDepTestLibraryOverrides: modules that restrict latest deps to a version range
  //    (e.g. spring-boot-starter-test:3.+ while latest is 4.x). These must override
  //    the require("latest.release") from library/testLibrary.
  // 2. pinLatestDeps pinned versions: when pinning is enabled, any dependency still using
  //    "latest.release" or "+" versions (e.g. transitive deps) gets pinned to a concrete
  //    version from the JSON file.
  if (otelProps.testLatestDeps) {
    // Pinning and overrides must NOT leak into build-tool configurations like Zinc (the
    // Scala compiler), where forcing e.g. scala-library to a JSON-pinned version breaks
    // compilation. They also must not affect e.g. japicmp's `tempConfig`, which resolves
    // `opentelemetry-instrumentation-bom:latest.release` directly against Maven Central.
    // Use an allow-list of configuration names rather than a deny-list so new build-tool
    // configurations stay safe by default.
    configureEach {
      if (!isCanBeResolved) return@configureEach
      // `latestDepTestLibrary` overrides apply ONLY to the main test/latestDepTest
      // configurations. They must NOT touch `compileClasspath`, because the whole point of
      // `library(old)` + `latestDepTestLibrary(newRange)` is to keep the agent compiling
      // against the old API while testing against the new one. Forcing the override onto
      // compileClasspath would upgrade the compileOnly `library(...)` version and break
      // compilation (e.g. scala-fork-join-2.8 compiles against scala 2.8 APIs,
      // vertx-sql-client-4.0 against generic vertx 4.0 APIs, elasticsearch-transport-5.0
      // against generic ES 5.0 APIs). Keep the prefix match: matching "test" anywhere
      // would also override custom suites that declare their own versions, such as
      // spring-integration's `springCloudStreamTest`.
      val applyOverrides = name.startsWith("test") || name.startsWith("latestDepTest")
      // Pinning of `latest.release`/`+` versions is applied across test-related
      // configurations and the main `compileClasspath`. compileClasspath is included so
      // that modules whose `library(...)` declarations resolve `latest.release` in latest
      // mode (e.g. gwt-2.0, which uses the post-2.10 `org.gwtproject` group only in latest
      // mode) get pinned versions on the agent's compile classpath. Pinning is safe on
      // compileClasspath because `lookupPinnedVersion` is a no-op for the concrete versions
      // declared via `library(...)`; only dynamic versions (latest.release / +) are affected.
      val applyPinning = pinLatestDeps &&
        (name.contains("test", ignoreCase = true) || name == "compileClasspath")
      if (!applyOverrides && !applyPinning) return@configureEach
      resolutionStrategy.eachDependency {
        if (applyOverrides) {
          // latestDepTestLibrary overrides take priority over pinned versions
          val override = latestDepTestLibraryOverrides["${requested.group}:${requested.name}"]
          if (override != null) {
            useVersion(override)
            return@eachDependency
          }
        }
        if (applyPinning) {
          val pinnedVersion = lookupPinnedVersion(requested.group, requested.name, requested.version)
          if (pinnedVersion != null) {
            useVersion(pinnedVersion)
          }
        }
      }
    }
  }
}

if (otelProps.testLatestDeps) {
  afterEvaluate {
    tasks {
      withType<JavaCompile>().configureEach {
        with(options) {
          // We may use methods that are deprecated in future versions, we check lint on the normal
          // build and don't need this for testLatestDeps.
          compilerArgs.add("-Xlint:-deprecation")
        }
      }
    }

    if (tasks.names.contains("latestDepTest")) {
      val latestDepTest = tasks.named<Test>("latestDepTest")
      tasks.named("test").configure {
        dependsOn(latestDepTest)
      }
    }
  }
} else {
  afterEvaluate {
    // Disable compiling latest dep tests for non latest dep builds in CI. This is needed to avoid
    // breaking build because of a new library version which could force backporting latest dep
    // fixes to release branches.
    // This is only needed for modules where base version and latest dep tests use a different
    // source directory.
    var latestDepCompileTaskNames = arrayOf("compileLatestDepTestJava", "compileLatestDepTestGroovy", "compileLatestDepTestScala")
    for (compileTaskName in latestDepCompileTaskNames) {
      if (tasks.names.contains(compileTaskName)) {
        tasks.named(compileTaskName).configure {
          enabled = false
        }
      }
    }
  }
}

val instrumentationName = computeInstrumentationName()

tasks {
  register<BaselineDependencyReport>("reportTestDependencyBaseline") {
    group = "verification"
    description = "Report drift between library dependencies and the baseline test suite's runtime artifacts"
    instrumentationProject.set(project.path)
    if (otelProps.testLatestDeps) {
      onlyIf("baseline dependency mode is required (omit -PtestLatestDeps=true)") { false }
      return@register
    }

    val expected = configurations.getByName("library").dependencies
      .filterIsInstance<ExternalModuleDependency>()
      .mapNotNull { it.fixedCoordinate() }
      .toSortedSet()
    expectedCoordinates.set(expected)
    val suiteName = testDependencyBaseline.suite.get()
    baselineSuite.set(suiteName)
    if (expected.isNotEmpty()) {
      val suite = testing.suites.withType<JvmTestSuite>().getByName(suiteName)
      val expectedModules = expected.map { it.substringBeforeLast(':') }.toSet()
      val runtime = configurations.getByName(suite.sources.runtimeClasspathConfigurationName)
      selectedCoordinates.set(
        runtime.incoming.artifactView {
          componentFilter { it is ModuleComponentIdentifier && "${it.group}:${it.module}" in expectedModules }
        }.artifacts.resolvedArtifacts.map { artifacts ->
          artifacts.map { it.id.componentIdentifier }
            .filterIsInstance<ModuleComponentIdentifier>()
            .map { "${it.group}:${it.module}:${it.version}" }
            .toSet()
        }
      )
    }
  }

  val generateInstrumentationVersionFile = register<DefaultTask>("generateInstrumentationVersionFile") {
    val name = instrumentationName
    val version = project.version as String
    inputs.property("instrumentation.name", name)
    inputs.property("instrumentation.version", version)

    val propertiesDir = layout.buildDirectory.dir("generated/instrumentationVersion/META-INF/io/opentelemetry/instrumentation/")
    outputs.dir(propertiesDir)

    doLast {
      File(propertiesDir.get().asFile, "$name.properties").writeText("version=$version")
    }
  }
}

pluginManager.withPlugin("io.opentelemetry.instrumentation.javaagent-instrumentation") {
  setExpectedTestScope(instrumentationName)
}
pluginManager.withPlugin("io.opentelemetry.instrumentation.library-instrumentation") {
  setExpectedTestScope(instrumentationName)
}
pluginManager.withPlugin("io.opentelemetry.instrumentation.javaagent-testing") {
  val parent = project.parent ?: return@withPlugin
  val sibling = parent.findProject("javaagent")
  if (sibling != null && sibling != project) {
    setExpectedTestScope("io.opentelemetry.${parent.name}")
  }
}

fun setExpectedTestScope(scopeName: String) {
  tasks.withType<Test>().configureEach {
    systemProperty("test.expectedInstrumentationScopeName", scopeName)
  }
}

fun computeInstrumentationName(): String {
  val name = when (projectDir.name) {
    "javaagent", "library", "library-autoconfigure" -> projectDir.parentFile.name
    else -> project.name
  }
  return "io.opentelemetry.$name"
}

sourceSets {
  main {
    output.dir("build/generated/instrumentationVersion", "builtBy" to "generateInstrumentationVersionFile")
  }
}
