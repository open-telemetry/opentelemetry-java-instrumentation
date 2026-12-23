/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.gradle

import java.nio.file.Path
import kotlin.io.path.writeText
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.gradle.api.Action
import org.gradle.api.DomainObjectCollection
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.artifacts.ExternalModuleDependency
import org.gradle.api.artifacts.ProjectDependency
import org.gradle.api.plugins.jvm.JvmTestSuite
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.testing.Test
import org.gradle.jvm.toolchain.JavaInstallationMetadata
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.jvm.toolchain.JavaToolchainService
import org.gradle.jvm.toolchain.JavaToolchainSpec
import org.gradle.kotlin.dsl.invoke
import org.gradle.testfixtures.ProjectBuilder
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testing.base.TestingExtension
import org.gradle.testing.base.TestSuite
import org.gradle.testing.base.TestSuiteTarget
import org.gradle.process.CommandLineArgumentProvider
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.api.Test as JunitTest

class TestSuiteExecutionsTest {
  private val project = ProjectBuilder.builder().build().also {
    it.pluginManager.apply("java-library")
    it.pluginManager.apply(TestSuiteExecutionsPlugin::class.java)
  }

  @JunitTest
  fun `unit tests helper rejects ordinary tests before registering or configuring the suite`() {
    for (javaPlugin in listOf("java", "java-library")) {
      for (withExecutionsPlugin in listOf(false, true)) {
        val plainProject = ProjectBuilder.builder().build()
        plainProject.pluginManager.apply(javaPlugin)
        if (withExecutionsPlugin) {
          plainProject.pluginManager.apply(TestSuiteExecutionsPlugin::class.java)
        }
        val suites = plainProject.extensions.getByType(TestingExtension::class.java).suites

        assertThatThrownBy { suites.unitTests() }
          .isInstanceOf(IllegalArgumentException::class.java)
          .hasMessageContaining("unitTests() requires the Javaagent testing plugin")
          .hasMessageContaining("io.opentelemetry.instrumentation.javaagent-testing")
          .hasMessageContaining("Use src/test")
        var configured = false
        assertThatThrownBy { suites.unitTests { configured = true } }
          .isInstanceOf(IllegalArgumentException::class.java)
          .hasMessageContaining("Use src/test")
        assertThatThrownBy { suites.unitTests("namedUnitTests") { configured = true } }
          .isInstanceOf(IllegalArgumentException::class.java)
          .hasMessageContaining("Use src/test")

        assertThat(configured).isFalse()
        assertThat(suites.names).doesNotContain("unitTests", "namedUnitTests")
        assertThat(plainProject.tasks.names).doesNotContain("unitTests", "compileUnitTestsJava", "namedUnitTests")
      }
    }
  }

  @JunitTest
  fun `named unit tests coexist and isolate dependencies and variants`() {
    project.pluginManager.apply("io.opentelemetry.instrumentation.javaagent-testing")
    suites().register("optInTest", JvmTestSuite::class.java)
    val baseline = suites().unitTests {
      dependencies { implementation.add("example:library:1.0") }
    }
    val named = suites().unitTests("customUNITTESTS") {
      dependencies { implementation.add("example:library:2.0") }
    }
    testing().executions {
      suite(named.name) { execution("Variant") {} }
    }
    assertThat(project.tasks.getByName("check").taskDependencies.getDependencies(null).map { it.name })
      .contains("unitTests", "customUNITTESTS", "customUNITTESTSVariant")
      .doesNotContain("optInTest", "unitTestsVariant")
    for ((suite, version) in listOf(baseline to "1.0", named to "2.0")) {
      assertThat(
        project.configurations.getByName(suite.sources.implementationConfigurationName)
          .dependencies.filterIsInstance<ProjectDependency>().map { it.path }
      ).containsExactly(project.path)
      assertThat(
        project.configurations.getByName(suite.sources.compileClasspathConfigurationName)
          .allDependencies.filterIsInstance<ExternalModuleDependency>()
          .filter { it.group == "example" }.map { it.version }
      ).containsExactly(version)
      assertBinding(test(suite.name), suite)
    }
    assertBinding(test("customUNITTESTSVariant"), named)
    assertThat(project.tasks.names).doesNotContain("unitTestsVariant")
  }

  @JunitTest
  fun `unit tests and their variants keep the project classpath and run without the agent`(@TempDir dir: Path) {
    dir.resolve("settings.gradle.kts").writeText("rootProject.name = \"unit-tests-fixture\"")
    dir.resolve("build.gradle.kts").writeText(
      """
      import io.opentelemetry.instrumentation.gradle.TestSuiteExecutionsPlugin
      import io.opentelemetry.instrumentation.gradle.executions
      import io.opentelemetry.instrumentation.gradle.unitTests

      plugins {
        id("io.opentelemetry.instrumentation.javaagent-testing")
      }

      apply<TestSuiteExecutionsPlugin>()

      val baseline = testing.suites.unitTests()
      val named = testing.suites.unitTests("customUNITTESTS")
      testing.executions {
        suites(baseline.name, named.name) { execution("Variant") {} }
      }

      tasks.register("verifyUnitTests") {
        doLast {
          for (suite in listOf(baseline, named)) {
            for (name in listOf(suite.name, suite.name + "Variant")) {
              val task = tasks.named<Test>(name).get()
              check(task.testClassesDirs.files == suite.sources.output.classesDirs.files)
              check(task.classpath === suite.sources.runtimeClasspath)
              check(task.jvmArgumentProviders.isEmpty())
              check(task.jvmArgs.none { it.startsWith("-javaagent:") })
            }
          }
        }
      }
      """.trimIndent()
    )
    GradleRunner.create()
      .withProjectDir(dir.toFile())
      .withPluginClasspath()
      .withArguments("verifyUnitTests", "--max-workers=1")
      .build()
  }

  @JunitTest
  fun `named unit tests reject invalid names before registering or configuring`() {
    project.pluginManager.apply("io.opentelemetry.instrumentation.javaagent-testing")
    var configured = false
    assertThatThrownBy { suites().unitTests("integrationTest") { configured = true } }
      .isInstanceOf(IllegalArgumentException::class.java)
      .hasMessageContaining("must end in unitTests")
    assertThat(configured).isFalse()
    assertThat(suites().names).doesNotContain("integrationTest")
    assertThat(project.tasks.names).doesNotContain("integrationTest", "compileIntegrationTestJava")
  }

  @JunitTest
  fun `unit tests helper includes only its suite in check and keeps test tasks lazy`() {
    project.pluginManager.apply("io.opentelemetry.instrumentation.javaagent-testing")
    val configuredTasks = mutableListOf<String>()
    project.tasks.withType(Test::class.java).configureEach {
      configuredTasks.add(name)
    }
    suites().register("optInTest", JvmTestSuite::class.java)
    suites().invoke {
      val unitTests = unitTests()
      assertThat(unitTests.name).isEqualTo("unitTests")
    }
    val unitTests = suites().named("unitTests", JvmTestSuite::class.java)

    assertThat(configuredTasks).isEmpty()
    assertThat(project.tasks.getByName("check").taskDependencies.getDependencies(null).map { it.name })
      .contains("test", "unitTests")
      .doesNotContain("optInTest")
    assertThat(configuredTasks).doesNotContain("optInTest")
    assertBinding(test("unitTests"), unitTests.get())
    assertThat(
      project.configurations.getByName(unitTests.get().sources.implementationConfigurationName)
        .dependencies.filterIsInstance<ProjectDependency>()
        .map { it.path }
    ).containsExactly(project.path)
  }

  @JunitTest
  fun `unit tests helper keeps dependencies separate from integration tests`() {
    project.pluginManager.apply("io.opentelemetry.instrumentation.javaagent-testing")
    project.dependencies.add("testImplementation", "example:library:1.0")
    project.dependencies.add("testImplementation", "example:integration-only:1.0")
    val unitTests = suites().unitTests {
      dependencies {
        implementation.add("example:library:2.0")
      }
    }

    assertThat(
      project.configurations.getByName(unitTests.sources.compileClasspathConfigurationName)
        .allDependencies.filterIsInstance<ExternalModuleDependency>()
        .filter { it.group == "example" }
        .map { "${it.name}:${it.version}" }
    ).containsExactly("library:2.0")
  }

  @JunitTest
  fun `suite lookup identifies owners without guessing from task names`() {
    project.pluginManager.apply("io.opentelemetry.instrumentation.javaagent-testing")
    val owners = mutableMapOf<String, String?>()
    project.tasks.withType(Test::class.java).configureEach {
      owners[name] = project.plugins.getPlugin(TestSuiteExecutionsPlugin::class.java).suiteFor(this)?.name
    }
    suites().unitTests()
    suites().register("plainUNITTESTS", JvmTestSuite::class.java).get()
    testing().executions {
      suite("test") { execution("UnitTests") {} }
      suites("test", "unitTests", "plainUNITTESTS") { execution("Experimental") {} }
    }
    project.tasks.register("standaloneUnitTests", Test::class.java)
    project.tasks.register("unitTestsStandalone", Test::class.java)

    listOf(
      "test",
      "testUnitTests",
      "testExperimental",
      "unitTests",
      "unitTestsExperimental",
      "plainUNITTESTS",
      "plainUNITTESTSExperimental",
      "standaloneUnitTests",
      "unitTestsStandalone"
    ).forEach { test(it) }

    assertThat(owners).containsExactlyInAnyOrderEntriesOf(
      mapOf(
        "test" to "test",
        "testUnitTests" to "test",
        "testExperimental" to "test",
        "unitTests" to "unitTests",
        "unitTestsExperimental" to "unitTests",
        "plainUNITTESTS" to "plainUNITTESTS",
        "plainUNITTESTSExperimental" to "plainUNITTESTS",
        "standaloneUnitTests" to null,
        "unitTestsStandalone" to null
      )
    )
  }

  @JunitTest
  fun `variant owner is available when tasks are eagerly configured`() {
    project.pluginManager.apply("io.opentelemetry.instrumentation.javaagent-testing")
    val owners = mutableMapOf<String, String?>()
    project.tasks.withType(Test::class.java).all {
      owners[name] = project.plugins.getPlugin(TestSuiteExecutionsPlugin::class.java).suiteFor(this)?.name
    }
    val unitTests = suites().unitTests()
    testing().executions {
      suite(unitTests.name) { execution("Variant") {} }
    }

    assertThat(owners).containsEntry("unitTests", "unitTests").containsEntry("unitTestsVariant", "unitTests")
  }

  @JunitTest
  fun `suite cap selects a lower launcher only for capped tasks by default`() {
    configureJavaVersions(null)

    assertLauncher("test", 23, enabled = true)
    assertLauncher("testVariant", 23, enabled = true)
    assertLauncher("uncappedTest", 25, enabled = true)
  }

  @JunitTest
  fun `explicit Java version below the cap runs all tasks on the requested launcher`() {
    configureJavaVersions(21)

    assertLauncher("test", 21, enabled = true)
    assertLauncher("testVariant", 21, enabled = true)
    assertLauncher("uncappedTest", 21, enabled = true)
  }

  @JunitTest
  fun `explicit Java version above the cap disables only capped tasks without changing the launcher`() {
    configureJavaVersions(24)

    assertLauncher("test", 24, enabled = false)
    assertLauncher("testVariant", 24, enabled = false)
    assertLauncher("uncappedTest", 24, enabled = true)
  }

  private fun configureJavaVersions(version: Int?) {
    project.pluginManager.apply("otel.dsl-conventions")
    project.extensions.create("otelJava", OtelJavaExtension::class.java)
    if (version != null) {
      project.extensions.extraProperties.set("testJavaVersion", version.toString())
    }
    val toolchains = testToolchains()
    val defaultLauncher = toolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) }
    project.tasks.withType(Test::class.java).configureEach {
      javaLauncher.convention(defaultLauncher)
    }
    suites().register("uncappedTest", JvmTestSuite::class.java)
    test("test") // Realize the default before declaring the cap, leaving the variant lazy.
    testing().executions {
      suite("test") {
        maxJavaVersion = JavaVersion.VERSION_23
        execution("Variant") {}
      }
    }
    project.configureTestJavaVersions(JavaVersion.VERSION_25, toolchains)
  }

  // Report the requested language version without requiring a local JDK for each selection.
  private fun testToolchains(): JavaToolchainService {
    val toolchains = project.extensions.getByType(JavaToolchainService::class.java)
    val current = toolchains.launcherFor {}.get()
    return object : JavaToolchainService by toolchains {
      override fun launcherFor(configure: Action<in JavaToolchainSpec>): Provider<JavaLauncher> {
        val spec = project.objects.newInstance(JavaToolchainSpec::class.java)
        configure.execute(spec)
        return spec.languageVersion.map { version ->
          object : JavaLauncher by current {
            override fun getMetadata() = object : JavaInstallationMetadata by current.metadata {
              override fun getLanguageVersion() = version
            }
          }
        }
      }
    }
  }

  private fun assertLauncher(name: String, version: Int, enabled: Boolean) {
    val task = test(name)
    assertThat(task.javaLauncher.get().metadata.languageVersion.asInt()).isEqualTo(version)
    assertThat(task.enabled).isEqualTo(enabled)
  }

  @JunitTest
  fun `Java test version selection combines suite and project limits`() {
    val limited = suites().register("limitedTest", JvmTestSuite::class.java).get()
    testing().executions {
      suite(limited.name) { maxJavaVersion = JavaVersion.VERSION_23 }
    }
    val task = test(limited.name)
    val executionsPlugin = project.plugins.getPlugin(TestSuiteExecutionsPlugin::class.java)
    assertThat(executionsPlugin.maxJavaVersionFor(task, JavaVersion.VERSION_21))
      .isEqualTo(JavaVersion.VERSION_21)
    assertThat(executionsPlugin.maxJavaVersionFor(task, JavaVersion.VERSION_25))
      .isEqualTo(JavaVersion.VERSION_23)
    assertThat(executionsPlugin.maxJavaVersionFor(task, null)).isEqualTo(JavaVersion.VERSION_23)
  }

  @JunitTest
  fun `bind default and named suites without new compilations or default tasks`() {
    val default = suite("test")
    val defaultTask = test("test")
    val named = suites().register("integrationTest", JvmTestSuite::class.java).get()
    val sources = project.extensions.getByType(SourceSetContainer::class.java).names.toSet()

    testing().executions {
      suite(default.name) { execution("Experimental") {} }
      suite(named.name) { execution("PreviewSemconv") {} }
    }

    assertThat(test("test")).isSameAs(defaultTask)
    assertBinding(test("test"), default)
    assertBinding(test("testExperimental"), default)
    assertBinding(test("integrationTest"), named)
    assertBinding(test("integrationTestPreviewSemconv"), named)
    assertThat(project.extensions.getByType(SourceSetContainer::class.java).names).isEqualTo(sources)
    assertThat(project.tasks.withType(Test::class.java).names).containsExactlyInAnyOrder(
      "test", "testExperimental", "integrationTest", "integrationTestPreviewSemconv"
    )
    assertThat(project.tasks.getByName("check").taskDependencies.getDependencies(null).map { it.name })
      .contains("test", "testExperimental", "integrationTest", "integrationTestPreviewSemconv")
    assertThat(project.tasks.names).doesNotContain("testPreviewSemconv", "integrationTestExperimental")
  }

  @JunitTest
  fun `collection selector configures only the explicitly named suites`() {
    val realizedTasks = mutableListOf<String>()
    project.tasks.withType(Test::class.java).configureEach { realizedTasks.add(name) }
    val integration = suites().register("integrationTest", JvmTestSuite::class.java)
    val untouched = suites().register("untouched", JvmTestSuite::class.java)

    testing().executions {
      suites("test", integration.name, integration.name) {
        allExecutions {
          jvmArgs("-Xss2m")
          systemProperty("selected", "true")
        }
        execution("Variant") {}
      }
    }

    assertThat(realizedTasks).isEmpty()
    integration.get()
    untouched.get()
    assertThat(test("test").systemProperties).containsEntry("selected", "true")
    assertThat(test("testVariant").systemProperties).containsEntry("selected", "true")
    assertThat(test("integrationTest").systemProperties).containsEntry("selected", "true")
    assertThat(test("integrationTestVariant").systemProperties).containsEntry("selected", "true")
    assertThat(test("integrationTestVariant").jvmArgs).containsExactly("-Xss2m")
    assertThat(test(untouched.name).systemProperties).doesNotContainKey("selected")
    assertThat(project.tasks.getByName("check").taskDependencies.getDependencies(null).map { it.name })
      .contains("testVariant", "integrationTestVariant")
      .doesNotContain("untouchedVariant")
  }

  @JunitTest
  fun `collection selector lazily configures suites registered later`() {
    suites().add(NonJvmTestSuite(project, "nonJvm"))
    testing().executions {
      allSuites {
        allExecutions {
          systemProperty("selected", "true")
        }
        execution("Variant") {}
      }
    }

    suites().register("lateTest", JvmTestSuite::class.java).get()

    assertThat(test("test").systemProperties).containsEntry("selected", "true")
    assertThat(test("lateTest").systemProperties).containsEntry("selected", "true")
    assertThat(test("lateTestVariant").systemProperties).containsEntry("selected", "true")
    assertThat(project.tasks.names).doesNotContain("nonJvmVariant")
    assertThat(project.tasks.getByName("check").taskDependencies.getDependencies(null).map { it.name })
      .contains("lateTest", "lateTestVariant")
  }

  @JunitTest
  fun `overlapping selectors configure earlier variants and realized tasks in phase order`() {
    val default = test("test")
    project.tasks.withType(Test::class.java).all {}
    val integration = suites().register("integrationTest", JvmTestSuite::class.java)
    val untouched = suites().register("untouched", JvmTestSuite::class.java)
    testing().executions {
      suites("test", integration.name) {
        allExecutions { jvmArgs("-Xss2m") }
      }
      suite("test") {
        allExecutions {
          jvmArgs("-XX:-OmitStackTraceInFastThrow")
          telemetryConfig("otel.common", "shared")
        }
      }
      suites("test", integration.name) {
        defaultExecution { jvmArgs("-XX:+UseSerialGC") }
        execution("Experimental") {
          jvmArgs("-XX:+HeapDumpOnOutOfMemoryError")
          telemetryConfig("otel.common", "experimental")
          filter.includeTestsMatching("example.*")
        }
      }
      suite("test") {
        defaultExecution {
          jvmArgs("-XX:+ExitOnOutOfMemoryError")
          filter.excludeTestsMatching("baseline.*")
        }
        execution("Disabled") {
          enabled = false
          telemetryConfig("otel.common", "disabled")
        }
      }
    }
    val earlyVariant = test("testExperimental")

    assertThat(default.jvmArgs)
      .containsExactly("-Xss2m", "-XX:-OmitStackTraceInFastThrow", "-XX:+UseSerialGC", "-XX:+ExitOnOutOfMemoryError")
    assertThat(default.systemProperties).containsEntry("metadataConfig", "otel.common=shared")
    assertThat(default.filter.excludePatterns).containsExactly("baseline.*")
    assertThat(default.enabled).isTrue()
    assertThat(earlyVariant.jvmArgs)
      .containsExactly("-Xss2m", "-XX:-OmitStackTraceInFastThrow", "-XX:+HeapDumpOnOutOfMemoryError")
    assertThat(earlyVariant.systemProperties).containsEntry("metadataConfig", "otel.common=experimental")
    assertThat(earlyVariant.filter.includePatterns).containsExactly("example.*")
    assertThat(earlyVariant.filter.excludePatterns).isEmpty()
    assertThat(test("testDisabled").jvmArgs).containsExactly("-Xss2m", "-XX:-OmitStackTraceInFastThrow")
    assertThat(test("testDisabled").systemProperties).containsEntry("metadataConfig", "otel.common=disabled")
    assertThat(test("testDisabled").enabled).isFalse()

    val integrationSuite = integration.get()
    assertThat(test(integration.name).jvmArgs).containsExactly("-Xss2m", "-XX:+UseSerialGC")
    assertThat(test(integration.name).filter.excludePatterns).isEmpty()
    assertThat(test("integrationTestExperimental").jvmArgs).containsExactly("-Xss2m", "-XX:+HeapDumpOnOutOfMemoryError")
    assertBinding(test("integrationTestExperimental"), integrationSuite)
    untouched.get()
    assertThat(test(untouched.name).jvmArgs).isEmpty()
    assertThat(project.tasks.getByName("check").taskDependencies.getDependencies(null).map { it.name })
      .contains("test", "testExperimental", "testDisabled", "integrationTest", "integrationTestExperimental")
      .doesNotContain("untouched", "integrationTestDisabled")
  }

  @JunitTest
  fun `all suites and named selectors compose without applying named settings to later suites`() {
    project.tasks.withType(Test::class.java).all {}
    testing().executions {
      suite("test") {
        allExecutions { jvmArgs("-Xss2m") }
      }
      allSuites {
        execution("Variant") { jvmArgs("-XX:+HeapDumpOnOutOfMemoryError") }
      }
    }
    suites().register("lateTest", JvmTestSuite::class.java).get()

    assertThat(test("lateTestVariant").jvmArgs).containsExactly("-XX:+HeapDumpOnOutOfMemoryError")
    assertThat(test("lateTest").jvmArgs).isEmpty()
    assertThat(test("testVariant").jvmArgs).containsExactly("-Xss2m", "-XX:+HeapDumpOnOutOfMemoryError")
  }

  @JunitTest
  fun `project execution selector rejects missing suites`() {
    assertThatThrownBy { testing().executions { suite("missing") {} } }
      .hasMessageContaining("Test suite 'missing' does not exist")
  }

  @JunitTest
  fun `project execution selector rejects non JVM suites`() {
    suites().add(NonJvmTestSuite(project, "nonJvm"))
    assertThatThrownBy { testing().executions { suite("nonJvm") {} } }
      .hasMessageContaining("Test suite 'nonJvm' is not a JVM test suite")
  }

  @JunitTest
  fun `late common settings are rejected across overlapping selectors before suite realization`() {
    val integration = suites().register("integrationTest", JvmTestSuite::class.java)
    assertThatThrownBy {
      testing().executions {
        allSuites { execution("Variant") {} }
        suite(integration.name) { allExecutions {} }
      }
    }.hasMessageContaining("Declare allExecutions before defaultExecution or execution for test suite 'integrationTest'")
  }

  @JunitTest
  fun `late common settings are rejected after default settings in the same selector`() {
    assertThatThrownBy {
      testing().executions {
        allSuites {
          defaultExecution {}
          allExecutions {}
        }
      }
    }.hasMessageContaining("Declare allExecutions before defaultExecution or execution for allSuites")
  }

  @JunitTest
  fun `telemetry settings compose and override without labeling ordinary properties`() {
    testing().executions {
      suite("test") {
        allExecutions {
          systemProperty("testLatestDeps", true)
          jvmArgs("-Djava.net.preferIPv4Stack=true")
          telemetryConfig("otel.common", "base")
          telemetryConfig("otel.shared", "true")
        }
        execution("Variant") {
          telemetryConfig("otel.common", "override")
          telemetryConfig("otel.variant", "true")
        }
      }
    }

    assertThat(test("test").systemProperties)
      .containsEntry("metadataConfig", "otel.common=base,otel.shared=true")
      .containsEntry("otel.common", "base")
      .containsEntry("otel.shared", "true")
      .doesNotContainKey("otel.variant")
    assertThat(test("testVariant").systemProperties)
      .containsEntry("metadataConfig", "otel.common=override,otel.shared=true,otel.variant=true")
      .containsEntry("otel.common", "override")
      .containsEntry("otel.shared", "true")
      .containsEntry("otel.variant", "true")
      .containsEntry("testLatestDeps", true)
    assertThat(test("testVariant").allJvmArgs).containsOnlyOnce("-Dotel.common=override")
    assertThat(test("testVariant").allJvmArgs).doesNotContain("-Dotel.common=base")
  }

  @JunitTest
  fun `default metadata stays unset and unconfigured suites stay untouched`() {
    val untouched = suites().register("untouched", JvmTestSuite::class.java).get()
    testing().executions {
      suite("test") {
        allExecutions {
          systemProperty("ordinary", "true")
        }
        execution("Variant") {
          telemetryConfig("otel.variant", "true")
        }
      }
    }

    assertThat(test("test").systemProperties).doesNotContainKey("metadataConfig")
    assertThat(test(untouched.name).systemProperties).doesNotContainKeys("ordinary", "metadataConfig")
    assertThat(project.tasks.getByName("check").taskDependencies.getDependencies(null).map { it.name })
      .doesNotContain(untouched.name)
  }

  @JunitTest
  fun `variants stay lazy and receive shared providers independently without flattening`() {
    var configuredTasks = 0
    var providerReads = 0
    project.tasks.withType(Test::class.java).configureEach {
      configuredTasks++
      jvmArgumentProviders.add(CommandLineArgumentProvider {
        providerReads++
        listOf("-javaagent:agent.jar")
      })
    }
    testing().executions {
      suite("test") {
        allExecutions {
          jvmArgs("-Xss2m")
        }
        execution("Variant") {}
      }
    }
    assertThat(configuredTasks).isZero()
    assertThat(providerReads).isZero()

    val variant = test("testVariant")
    assertThat(configuredTasks).isEqualTo(1)
    assertThat(providerReads).isZero()
    assertThat(variant.jvmArgs).containsExactly("-Xss2m")
    assertThat(variant.jvmArgumentProviders).hasSize(1)
    assertThat(variant.allJvmArgs).containsOnlyOnce("-javaagent:agent.jar")
    assertThat(configuredTasks).isEqualTo(1)
    assertThat(test("test").jvmArgumentProviders).hasSize(1)
    assertThat(test("test").jvmArgumentProviders.single()).isNotSameAs(variant.jvmArgumentProviders.single())
    assertThat(test("test").allJvmArgs).containsOnlyOnce("-javaagent:agent.jar")
  }

  @JunitTest
  fun `default configuration remains lazy until its task is realized`() {
    var configurationCount = 0
    testing().executions {
      suite("test") {
        defaultExecution {
          configurationCount++
          systemProperty("default", "true")
        }
        execution("Variant") {}
      }
    }

    assertThat(configurationCount).isZero()
    assertThat(test("testVariant").systemProperties).doesNotContainKey("default")
    assertThat(configurationCount).isZero()
    assertThat(test("test").systemProperties).containsEntry("default", "true")
    assertThat(configurationCount).isEqualTo(1)
  }

  @JunitTest
  fun `reject empty suffixes`() {
    assertThatThrownBy {
      testing().executions {
        allSuites { execution("") {} }
      }
    }.isInstanceOf(IllegalArgumentException::class.java)
      .hasMessageContaining("non-empty suffix")
  }

  @JunitTest
  fun `reject duplicate suffixes across overlapping selectors`() {
    assertThatThrownBy {
      testing().executions {
        allSuites { execution("Variant") {} }
        suite("test") { execution("Variant") {} }
      }
    }.isInstanceOf(IllegalArgumentException::class.java)
      .hasMessageContaining("Execution variant 'Variant' is already registered for test suite 'test'")
  }

  @JunitTest
  fun `reject multiple project execution blocks`() {
    testing().executions {}
    assertThatThrownBy { testing().executions {} }
      .hasMessageContaining("Declare one testing.executions block per project")
  }

  private fun testing() = project.extensions.getByType(TestingExtension::class.java)

  private fun suites() = testing().suites

  private fun suite(name: String) = suites().getByName(name) as JvmTestSuite

  private fun test(name: String) = project.tasks.getByName(name) as Test

  private fun assertBinding(task: Test, suite: JvmTestSuite) {
    assertThat(task.testClassesDirs.files).isEqualTo(suite.sources.output.classesDirs.files)
    // Inspect the file collection graph without resolving the suite's external test dependencies.
    assertThat(task.classpath).isSameAs(suite.sources.runtimeClasspath)
  }

  private class NonJvmTestSuite(private val project: Project, private val suiteName: String) : TestSuite {
    override fun getName() = suiteName

    override fun getTargets(): DomainObjectCollection<out TestSuiteTarget> =
      project.objects.domainObjectSet(TestSuiteTarget::class.java)
  }
}
