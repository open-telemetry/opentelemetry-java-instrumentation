import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import com.github.jk1.license.filter.LicenseBundleNormalizer
import com.github.jk1.license.render.InventoryMarkdownReportRenderer
import org.spdx.sbom.gradle.SpdxSbomTask
import java.nio.file.Files
import java.util.UUID
import java.util.regex.Pattern

plugins {
  id("com.github.jk1.dependency-license-report")

  id("otel.java-conventions")
  id("otel.nullaway-conventions")
  id("otel.publish-conventions")
  id("io.opentelemetry.instrumentation.javaagent-shadowing")
  id("org.spdx.sbom")
}

description = "OpenTelemetry Javaagent"
group = "io.opentelemetry.javaagent"

// this configuration collects libs that will be placed in the bootstrap classloader
val bootstrapLibs = configurations.create("bootstrapLibs") {
  isCanBeResolved = true
  isCanBeConsumed = false
}
// this configuration collects only required instrumentations and agent machinery
val baseJavaagentLibs = configurations.create("baseJavaagentLibs") {
  isCanBeResolved = true
  isCanBeConsumed = false
}
// this configuration collects libs that will be placed in the agent classloader, isolated from the instrumented application code
val javaagentLibs = configurations.create("javaagentLibs") {
  isCanBeResolved = true
  isCanBeConsumed = false
  extendsFrom(baseJavaagentLibs)
}

// exclude dependencies that are to be placed in bootstrap from agent libs - they won't be added to inst/
listOf(baseJavaagentLibs, javaagentLibs).forEach {
  it.run {
    exclude("io.opentelemetry", "opentelemetry-api")
    exclude("io.opentelemetry", "opentelemetry-common")
    exclude("io.opentelemetry", "opentelemetry-context")
    exclude("io.opentelemetry.semconv", "opentelemetry-semconv")
    exclude("io.opentelemetry.semconv", "opentelemetry-semconv-incubating")
    // events API and metrics advice API
    exclude("io.opentelemetry", "opentelemetry-api-incubator")
  }
}

val licenseReportDependencies = configurations.create("licenseReportDependencies") {
  extendsFrom(bootstrapLibs)
  extendsFrom(baseJavaagentLibs)
}

val log4jStartupRuntime = configurations.create("log4jStartupRuntime") {
  isCanBeResolved = true
  isCanBeConsumed = false
}
val log4jStartupJpl = configurations.create("log4jStartupJpl") {
  isCanBeResolved = true
  isCanBeConsumed = false
  isTransitive = false
}
val log4jStartupCopyOnWriteRuntime = configurations.create("log4jStartupCopyOnWriteRuntime") {
  isCanBeResolved = true
  isCanBeConsumed = false
}
val log4jStartupVersion = "2.26.1"
// Newer Log4j versions no longer ship a built-in copy-on-write thread context map.
val log4jStartupCopyOnWriteVersion = "2.23.1"

// Keep child-JVM fixtures off JUnit's discovery classpath.
val log4jStartup = sourceSets.create("log4jStartup")

dependencies {
  bootstrapLibs(project(":instrumentation-api"))
  // opentelemetry-api is an api dependency of :instrumentation-api, but opentelemetry-api-incubator is not
  bootstrapLibs("io.opentelemetry:opentelemetry-api-incubator")
  bootstrapLibs("io.opentelemetry.semconv:opentelemetry-semconv-incubating")
  bootstrapLibs(project(":instrumentation-api-incubator"))
  bootstrapLibs(project(":instrumentation-annotations-support"))
  bootstrapLibs(project(":javaagent-bootstrap"))

  // extension-api contains both bootstrap packages and agent packages
  bootstrapLibs(project(":javaagent-extension-api")) {
    // exclude javaagent dependencies from the bootstrap classpath
    exclude("net.bytebuddy")
    exclude("org.ow2.asm")
    exclude("io.opentelemetry", "opentelemetry-sdk")
    exclude("io.opentelemetry", "opentelemetry-sdk-extension-autoconfigure")
    exclude("io.opentelemetry", "opentelemetry-sdk-extension-autoconfigure-spi")
  }
  baseJavaagentLibs(project(":javaagent-extension-api"))

  baseJavaagentLibs(project(":javaagent-tooling"))
  baseJavaagentLibs(project(":javaagent-internal-logging-application"))
  baseJavaagentLibs(project(":javaagent-internal-logging-simple", configuration = "shadow"))
  baseJavaagentLibs(project(":muzzle"))
  baseJavaagentLibs(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.0:javaagent"))
  baseJavaagentLibs(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.4:javaagent"))
  baseJavaagentLibs(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.10:javaagent"))
  baseJavaagentLibs(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.15:javaagent"))
  baseJavaagentLibs(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.27:javaagent"))
  baseJavaagentLibs(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.31:javaagent"))
  baseJavaagentLibs(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.32:javaagent"))
  baseJavaagentLibs(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.37:javaagent"))
  baseJavaagentLibs(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.38:javaagent"))
  baseJavaagentLibs(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.40:javaagent"))
  baseJavaagentLibs(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.42:javaagent"))
  baseJavaagentLibs(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.47:javaagent"))
  baseJavaagentLibs(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.50:javaagent"))
  baseJavaagentLibs(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.56:javaagent"))
  baseJavaagentLibs(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.57:javaagent"))
  baseJavaagentLibs(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.59:javaagent"))
  baseJavaagentLibs(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.63:javaagent"))
  baseJavaagentLibs(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.65:javaagent"))
  baseJavaagentLibs(project(":instrumentation:opentelemetry-instrumentation-api:opentelemetry-instrumentation-api-1.14:javaagent"))
  baseJavaagentLibs(project(":instrumentation:opentelemetry-instrumentation-annotations-1.16:javaagent"))
  baseJavaagentLibs(project(":instrumentation:executors:javaagent"))
  baseJavaagentLibs(project(":instrumentation:internal:internal-application-logger:javaagent"))
  baseJavaagentLibs(project(":instrumentation:internal:internal-class-loader:javaagent", configuration = "shaded"))
  baseJavaagentLibs(project(":instrumentation:internal:internal-eclipse-osgi-3.6:javaagent"))
  baseJavaagentLibs(project(":instrumentation:internal:internal-lambda:javaagent"))
  baseJavaagentLibs(project(":instrumentation:internal:internal-reflection:javaagent"))
  baseJavaagentLibs(project(":instrumentation:internal:internal-url-class-loader:javaagent"))

  // concurrentlinkedhashmap-lru and weak-lock-free are copied in to the instrumentation-api module
  licenseReportDependencies("com.googlecode.concurrentlinkedhashmap:concurrentlinkedhashmap-lru:1.4.2")
  licenseReportDependencies("com.blogspot.mydailyjava:weak-lock-free:0.18")
  licenseReportDependencies(project(":javaagent-internal-logging-simple")) // need the non-shadow versions

  testCompileOnly(project(":javaagent-bootstrap"))
  testCompileOnly(project(":javaagent-extension-api"))
  testCompileOnly(project(":instrumentation:internal:internal-application-logger:bootstrap"))

  testImplementation("io.opentelemetry.javaagent:opentelemetry-testing-common")
  testImplementation("io.opentracing.contrib.dropwizard:dropwizard-opentracing:0.2.2")
  add(log4jStartup.compileOnlyConfigurationName, "io.opentelemetry:opentelemetry-api")
  add(log4jStartup.compileOnlyConfigurationName, "org.apache.logging.log4j:log4j-core:$log4jStartupVersion")
  log4jStartupRuntime("io.opentelemetry:opentelemetry-api")
  log4jStartupRuntime("org.apache.logging.log4j:log4j-core:$log4jStartupVersion")
  log4jStartupRuntime("com.lmax:disruptor:3.4.2")
  log4jStartupJpl("org.apache.logging.log4j:log4j-jpl:$log4jStartupVersion")
  log4jStartupCopyOnWriteRuntime("io.opentelemetry:opentelemetry-api")
  log4jStartupCopyOnWriteRuntime("org.apache.logging.log4j:log4j-core:$log4jStartupCopyOnWriteVersion")
  log4jStartupCopyOnWriteRuntime("org.apache.logging.log4j:log4j-jpl:$log4jStartupCopyOnWriteVersion")
}

val javaagentDependencies = dependencies

// collect all bootstrap and javaagent instrumentation dependencies
project(":instrumentation").subprojects {
  val subProj = this

  plugins.withId("otel.javaagent-bootstrap") {
    javaagentDependencies.run {
      add(bootstrapLibs.name, project(subProj.path))
    }
  }

  plugins.withId("otel.javaagent-instrumentation") {
    javaagentDependencies.run {
      // exclude :instrumentation:internal:internal-class-loader:javaagent we added the shaded
      // configuration from it to baseJavaagentLibs
      if (!subProj.path.contains("internal-class-loader")) {
        add(javaagentLibs.name, project(subProj.path))
      }
    }
  }

  plugins.withId("otel.sdk-extension") {
    javaagentDependencies.run {
      add(javaagentLibs.name, project(subProj.path))
    }
  }
}

tasks {
  processResources {
    from(rootProject.file("licenses")) {
      into("META-INF/licenses")
    }
  }

  val buildBootstrapLibs = register<ShadowJar>("buildBootstrapLibs") {
    configurations = listOf(bootstrapLibs)

    // exclude the agent part of the javaagent-extension-api; these classes will be added in relocate tasks
    exclude("io/opentelemetry/javaagent/extension/**")

    duplicatesStrategy = DuplicatesStrategy.FAIL

    archiveFileName.set("bootstrapLibs.jar")
  }

  val relocateBaseJavaagentLibs = register<ShadowJar>("relocateBaseJavaagentLibs") {
    configurations = listOf(baseJavaagentLibs)

    excludeBootstrapClasses()

    duplicatesStrategy = DuplicatesStrategy.FAIL
    exclude("META-INF/LICENSE")
    exclude("META-INF/NOTICE")
    exclude("META-INF/maven/**")
    exclude("META-INF/versions/*/OSGI-INF/MANIFEST.MF")

    archiveFileName.set("baseJavaagentLibs-relocated.jar")
  }

  val relocateJavaagentLibs = register<ShadowJar>("relocateJavaagentLibs") {
    configurations = listOf(javaagentLibs)

    excludeBootstrapClasses()
    // remove MPL licensed content
    exclude("okhttp3/internal/publicsuffix/PublicSuffixDatabase.list")

    duplicatesStrategy = DuplicatesStrategy.FAIL
    filesMatching("META-INF/io/opentelemetry/instrumentation/**") {
      duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    }
    exclude("META-INF/LICENSE")
    exclude("META-INF/NOTICE")
    exclude("META-INF/maven/**")
    exclude("META-INF/versions/*/OSGI-INF/MANIFEST.MF")

    archiveFileName.set("javaagentLibs-relocated.jar")
  }

  // Includes everything needed for OOTB experience
  val shadowJar = named<ShadowJar>("shadowJar") {
    dependsOn(buildBootstrapLibs)
    from(zipTree(buildBootstrapLibs.get().archiveFile))

    dependsOn(relocateJavaagentLibs)
    isolateClasses(relocateJavaagentLibs.get().archiveFile)

    duplicatesStrategy = DuplicatesStrategy.FAIL

    archiveClassifier.set("")

    manifest {
      attributes(jar.get().manifest.attributes)
      attributes(
        "Main-Class" to "io.opentelemetry.javaagent.OpenTelemetryAgent",
        "Agent-Class" to "io.opentelemetry.javaagent.OpenTelemetryAgent",
        "Premain-Class" to "io.opentelemetry.javaagent.OpenTelemetryAgent",
        "Can-Redefine-Classes" to true,
        "Can-Retransform-Classes" to true,
      )
    }
  }

  // Includes only the agent machinery and required instrumentations
  val baseJavaagentJar = register<ShadowJar>("baseJavaagentJar") {
    dependsOn(buildBootstrapLibs)
    from(zipTree(buildBootstrapLibs.get().archiveFile))

    dependsOn(relocateBaseJavaagentLibs)
    isolateClasses(relocateBaseJavaagentLibs.get().archiveFile)

    duplicatesStrategy = DuplicatesStrategy.FAIL

    archiveClassifier.set("base")

    manifest {
      attributes(shadowJar.get().manifest.attributes)
    }
  }

  jar {
    // Empty jar that cannot be used for anything and isn't published.
    archiveClassifier.set("dontuse")
  }

  configurations.create("baseJar") {
    isCanBeConsumed = true
    isCanBeResolved = false
  }

  artifacts {
    add("baseJar", baseJavaagentJar)
  }

  assemble {
    dependsOn(shadowJar, baseJavaagentJar)
  }

  if (findProperty("removeJarVersionNumbers") == "true") {
    withType<AbstractArchiveTask>().configureEach {
      archiveVersion.set("")
    }
  }

  withType<Test>().configureEach {
    dependsOn(shadowJar)

    jvmArgs("-Dotel.javaagent.debug=true")
    jvmArgs("-Dotel.traces.exporter=none")
    jvmArgs("-Dotel.metrics.exporter=none")
    jvmArgs("-Dotel.logs.exporter=none")

    jvmArgumentProviders.add(JavaagentProvider(shadowJar.flatMap { it.archiveFile }.map { it.asFile.absolutePath }))

    testLogging {
      events("started")
    }
  }

  test {
    jvmArgumentProviders.add(
      Log4jStartupClasspathProvider(log4jStartup.output, log4jStartupRuntime, log4jStartupJpl, log4jStartupCopyOnWriteRuntime)
    )
  }

  val cleanLicenses = register<Delete>("cleanLicenses") {
    delete(rootProject.file("licenses"))
  }

  val trimLicenseTrailingWhitespace = register<DefaultTask>("trimLicenseTrailingWhitespace") {
    val licenseFile = rootDir.toPath().resolve("licenses/licenses.md")
    val newline = System.lineSeparator()
    doLast {
      if (Files.exists(licenseFile)) {
        val content = String(Files.readAllBytes(licenseFile), Charsets.UTF_8)
        val normalized = content.lineSequence()
          .map { it.trimEnd() }
          .toList()
          .dropLastWhile { it.isEmpty() }
          .joinToString(newline) + newline
        Files.write(licenseFile, normalized.toByteArray(Charsets.UTF_8))
      }
    }
  }

  val removeLicenseDate = register<DefaultTask>("removeLicenseDate") {
    // removing the license report date makes it idempotent
    val rootDirPath = rootDir.toPath()
    doLast {
      val filePath = rootDirPath.resolve("licenses").resolve("licenses.md")
      if (Files.exists(filePath)) {
        val datePattern =
          Pattern.compile("^_[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2} .*_$")
        val lines = Files.readAllLines(filePath)
        // 4th line contains the timestamp of when the license report was generated, replace it with
        // an empty line
        if (lines.size > 3 && datePattern.matcher(lines[3]).matches()) {
          lines[3] = ""
          Files.write(filePath, lines)
        }
      }
    }
  }

  val generateLicenseReportEnabled = providers.provider {
    gradle.startParameter.taskNames.any { it.equals("generateLicenseReport") }
  }
  val generateLicenseReportTask = named("generateLicenseReport")
  generateLicenseReportTask.configure {
    dependsOn(cleanLicenses)
    finalizedBy(trimLicenseTrailingWhitespace)
    finalizedBy(removeLicenseDate)
    // disable licence report generation unless this task is explicitly run
    // the files produced by this task are used by other tasks without declaring them as dependency
    // which gradle considers an error
    enabled = enabled && generateLicenseReportEnabled.get()
    // License report plugin is not configuration cache compatible
    // https://github.com/jk1/Gradle-License-Report/issues/280
    notCompatibleWithConfigurationCache("License report plugin uses Project at execution time")
  }
  val parentSpotlessMiscTask = project.parent?.tasks?.named("spotlessMisc")
  if (generateLicenseReportEnabled.get()) {
    parentSpotlessMiscTask?.configure {
      dependsOn(generateLicenseReportTask)
    }
  }

  // Because we reconfigure publishing to only include the shadow jar, the Gradle metadata is not correct.
  // Since we are fully bundled and have no dependencies, Gradle metadata wouldn't provide any advantage over
  // the POM anyways so in practice we shouldn't be losing anything.
  withType<GenerateModuleMetadata>().configureEach {
    enabled = false
  }
}

// Don't publish non-shadowed jar (shadowJar is in shadowRuntimeElements)
with(components["java"] as AdhocComponentWithVariants) {
  configurations.forEach {
    withVariantsFromConfiguration(configurations["apiElements"]) {
      skip()
    }
    withVariantsFromConfiguration(configurations["runtimeElements"]) {
      skip()
    }
  }
}

spdxSbom {
  targets {
    // Create a target to match the published jar name.
    // This is used for the task name (spdxSbomFor<SbomName>)
    // and output file (<sbomName>.spdx.json).
    create("opentelemetry-javaagent") {
      configurations.set(listOf("baseJavaagentLibs"))
      scm {
        uri.set("https://github.com/" + System.getenv("GITHUB_REPOSITORY"))
        revision.set(System.getenv("GITHUB_SHA"))
      }
      document {
        name.set("opentelemetry-javaagent")
        namespace.set("https://opentelemetry.io/spdx/" + UUID.randomUUID())
      }
    }
  }
}
tasks.withType<AbstractPublishToMaven> {
  dependsOn("spdxSbom")
}
project.afterEvaluate {
  tasks.withType<Sign>().configureEach {
    mustRunAfter(tasks.withType<SpdxSbomTask>())
  }
  tasks.withType<PublishToMavenLocal>().configureEach {
    this.publication.artifact("${layout.buildDirectory.get()}/spdx/opentelemetry-javaagent.spdx.json") {
      classifier = "spdx"
      extension = "json"
    }
  }
}

licenseReport {
  outputDir = rootProject.layout.projectDirectory.dir("licenses").asFile.absolutePath

  renderers = arrayOf(InventoryMarkdownReportRenderer())

  configurations = arrayOf(licenseReportDependencies.name)

  excludeBoms = true

  excludeGroups = arrayOf(
    "io\\.opentelemetry\\.instrumentation",
    "io\\.opentelemetry\\.javaagent",
    "io\\.opentelemetry\\.dummy\\..*",
  )

  excludes = arrayOf(
    "io.opentelemetry:opentelemetry-bom-alpha",
    "opentelemetry-java-instrumentation:dependencyManagement",
    "opentelemetry-java-instrumentation.instrumentation.executors:javaagent-common",
  )

  filters = arrayOf(LicenseBundleNormalizer("$projectDir/license-normalizer-bundle.json", true))
}

fun CopySpec.isolateClasses(jar: Provider<RegularFile>) {
  from(zipTree(jar)) {
    // important to keep prefix "inst" short, as it is prefixed to lots of strings in runtime mem
    into("inst")
    rename("(^.*)\\.class\$", "\$1.classdata")
    exclude("""^LICENSE$""")
    exclude("META-INF/LICENSE.txt")
    exclude("META-INF/INDEX.LIST")
    exclude("META-INF/*.DSA")
    exclude("META-INF/*.SF")
    exclude("META-INF/maven/**")
    exclude("META-INF/MANIFEST.MF")
  }
}

// exclude bootstrap projects from javaagent libs - they won't be added to inst/
fun ShadowJar.excludeBootstrapClasses() {
  dependencies {
    exclude(project(":instrumentation-api"))
    exclude(project(":instrumentation-api-incubator"))
    exclude(project(":instrumentation-annotations-support"))
    exclude(project(":javaagent-bootstrap"))
  }

  // exclude the bootstrap part of the javaagent-extension-api
  exclude("io/opentelemetry/javaagent/bootstrap/**")
}

class JavaagentProvider(
  @Input
  val agentJarPath: Provider<String>,
) : CommandLineArgumentProvider {
  override fun asArguments(): Iterable<String> = listOf(
    "-javaagent:${agentJarPath.get()}",
    "-Dotel.javaagent.testing.transform-safe-logging.enabled=true"
  )
}

class Log4jStartupClasspathProvider(
  @Classpath val probeClasspath: FileCollection,
  @Classpath val runtime: FileCollection,
  @Classpath val jpl: FileCollection,
  @Classpath val copyOnWriteRuntime: FileCollection,
) : CommandLineArgumentProvider {
  override fun asArguments(): Iterable<String> = listOf(
    "-Dlog4jStartup.probeClasspath=${probeClasspath.asPath}",
    "-Dlog4jStartup.runtime=${runtime.asPath}",
    "-Dlog4jStartup.jpl=${jpl.singleFile.absolutePath}",
    "-Dlog4jStartup.copyOnWriteRuntime=${copyOnWriteRuntime.asPath}",
  )
}
