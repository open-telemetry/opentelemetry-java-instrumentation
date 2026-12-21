/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.gradle

import org.gradle.api.Action
import org.gradle.api.JavaVersion
import org.gradle.api.NamedDomainObjectCollection
import org.gradle.api.Plugin
import org.gradle.api.PolymorphicDomainObjectContainer
import org.gradle.api.Project
import org.gradle.api.plugins.ExtensionAware
import org.gradle.api.plugins.jvm.JvmTestSuite
import org.gradle.api.tasks.testing.Test
import org.gradle.testing.base.TestingExtension
import org.gradle.testing.base.TestSuite

class TestSuiteExecutionsPlugin : Plugin<Project> {
  private val variantSuites = mutableMapOf<String, JvmTestSuite>()
  private val earlyTaskConfiguration = mutableListOf<() -> Unit>()
  private var collectingDeclarations = true

  override fun apply(project: Project) {
    project.pluginManager.apply("jvm-test-suite")
    project.extensions.getByType(TestingExtension::class.java).suites
      .withType(JvmTestSuite::class.java).configureEach {
        (this as ExtensionAware).extensions.add("executions", TestSuiteExecutions(project, this))
      }
    project.afterEvaluate {
      collectingDeclarations = false
      earlyTaskConfiguration.forEach { it() }
      earlyTaskConfiguration.clear()
    }
  }

  internal fun configureExecutionTask(configure: () -> Unit) {
    // A task realized during the build script can still receive common settings from later blocks.
    if (collectingDeclarations) {
      earlyTaskConfiguration.add(configure)
    } else {
      configure()
    }
  }

  fun suiteFor(task: Test): JvmTestSuite? =
    task.project.extensions.getByType(TestingExtension::class.java).suites
      .findByName(task.name) as? JvmTestSuite ?: variantSuites[task.name]

  internal fun maxJavaVersionFor(task: Test, projectMaxJavaVersion: JavaVersion?): JavaVersion? {
    val suiteMaxJavaVersion = suiteFor(task)?.executionConventions?.maxJavaVersion
    return listOfNotNull(suiteMaxJavaVersion, projectMaxJavaVersion).minOrNull()
  }

  internal fun registerVariant(suite: JvmTestSuite, taskName: String) {
    variantSuites[taskName] = suite
  }
}

/** Register Javaagent helper unit tests with the current project as a dependency and include them in check. */
fun PolymorphicDomainObjectContainer<TestSuite>.unitTests(
  action: Action<JvmTestSuite> = Action {},
): JvmTestSuite = unitTests("unitTests", action)

/** Register a named Javaagent helper unit test suite. */
fun PolymorphicDomainObjectContainer<TestSuite>.unitTests(
  name: String,
  action: Action<JvmTestSuite> = Action {},
): JvmTestSuite {
  val defaultSuite = findByName("test") as? ExtensionAware
  val conventions = defaultSuite?.extensions?.findByType(TestSuiteExecutions::class.java)
  require(conventions?.javaagentTestingApplied == true) {
    "unitTests() requires the Javaagent testing plugin (otel.javaagent-testing / " +
      "io.opentelemetry.instrumentation.javaagent-testing). Use src/test for ordinary Java or library tests."
  }
  require(name.endsWith("unitTests", ignoreCase = true)) {
    "Unit test suite name '$name' must end in unitTests"
  }
  val suite = create(name, JvmTestSuite::class.java) {
    dependencies {
      implementation.add(project())
    }
    action.execute(this)
  }
  suite.executionConventions.includeInCheck()
  return suite
}

fun JvmTestSuite.executions(action: Action<TestSuiteExecutions>) {
  executionConventions.configure(action)
}

internal val JvmTestSuite.executionConventions: TestSuiteExecutions
  get() = (this as ExtensionAware).extensions.getByType(TestSuiteExecutions::class.java)

fun NamedDomainObjectCollection<TestSuite>.executions(
  vararg suiteNames: String,
  action: Action<TestSuiteExecutions>,
) {
  if (suiteNames.isEmpty()) {
    withType(JvmTestSuite::class.java).configureEach { executions(action) }
  } else {
    suiteNames.distinct().forEach { suiteName ->
      named(suiteName).configure {
        require(this is JvmTestSuite) { "Test suite '$suiteName' is not a JVM test suite" }
        executions(action)
      }
    }
  }
}

/** Configuration of a suite's existing default execution and explicit variants. */
class TestSuiteExecutions internal constructor(
  private val project: Project,
  private val suite: JvmTestSuite,
) {
  /** Maximum Java version for the suite's default execution and variants. */
  var maxJavaVersion: JavaVersion? = null

  internal val javaagentTestingApplied: Boolean
    get() = project.pluginManager.hasPlugin("io.opentelemetry.instrumentation.javaagent-testing")

  private val common = mutableListOf<Action<Test>>()
  private val defaultOnly = mutableListOf<Action<Test>>()
  private val variants = linkedMapOf<String, Action<Test>>()
  private var defaultWired = false

  fun configureEach(action: Action<Test>) {
    common.add(action)
  }

  /** Configure the suite's default execution after common configuration. */
  fun configureDefault(action: Action<Test>) {
    defaultOnly.add(action)
  }

  /** The suffix is appended to the suite name, e.g. test + Experimental. */
  fun register(suffix: String, action: Action<Test>) {
    require(suffix.isNotBlank()) { "An execution variant needs a non-empty suffix" }
    require(!variants.containsKey(suffix)) { "Execution variant '$suffix' is already registered" }
    variants[suffix] = action
  }

  internal fun includeInCheck() {
    project.tasks.named("check").configure {
      dependsOn(suite)
    }
  }

  internal fun configure(action: Action<TestSuiteExecutions>) {
    val previousVariantCount = variants.size
    action.execute(this)

    val plugin = project.plugins.getPlugin(TestSuiteExecutionsPlugin::class.java)
    if (!defaultWired) {
      defaultWired = true
      includeInCheck()
      suite.targets.configureEach {
        testTask.configure {
          plugin.configureExecutionTask {
            common.forEach { it.execute(this) }
            defaultOnly.forEach { it.execute(this) }
          }
        }
      }
    }
    variants.entries.drop(previousVariantCount).forEach { (suffix, variant) ->
      val taskName = suite.name + suffix
      plugin.registerVariant(suite, taskName)
      val task = project.tasks.register(taskName, Test::class.java) {
        testClassesDirs = suite.sources.output.classesDirs
        classpath = suite.sources.runtimeClasspath
        plugin.configureExecutionTask {
          common.forEach { it.execute(this) }
          variant.execute(this)
        }
      }
      project.tasks.named("check").configure {
        dependsOn(task)
      }
    }
  }
}

internal fun isTestJavaVersionAllowed(
  testJavaVersion: JavaVersion,
  minJavaVersion: JavaVersion,
  maxJavaVersion: JavaVersion?,
): Boolean =
  testJavaVersion >= minJavaVersion && (maxJavaVersion == null || testJavaVersion <= maxJavaVersion)

internal fun defaultTestJavaVersion(
  maxJavaVersion: JavaVersion?,
  repositoryDefaultJavaToolchainVersion: JavaVersion,
): JavaVersion? = maxJavaVersion?.takeIf { it < repositoryDefaultJavaToolchainVersion }

/** Apply a telemetry setting to the test JVM and to the collected metadata profile. */
fun Test.telemetryConfig(key: String, value: String) {
  val settings = extensions.findByType(TelemetrySettings::class.java)
    ?: TelemetrySettings().also { extensions.add("telemetrySettings", it) }
  settings.values[key] = value
  systemProperty(key, value)
  systemProperty("metadataConfig", settings.values.entries.joinToString(",") { "${it.key}=${it.value}" })
}

private class TelemetrySettings {
  val values = linkedMapOf<String, String>()
}
