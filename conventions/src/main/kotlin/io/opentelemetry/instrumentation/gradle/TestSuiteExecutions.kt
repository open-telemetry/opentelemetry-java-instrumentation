/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.gradle

import org.gradle.api.Action
import org.gradle.api.InvalidUserDataException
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

  override fun apply(project: Project) {
    project.pluginManager.apply("jvm-test-suite")
    project.extensions.getByType(TestingExtension::class.java).suites
      .withType(JvmTestSuite::class.java).configureEach {
        (this as ExtensionAware).extensions.add("executions", TestSuiteExecutions(project, this))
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

/** Configure test executions separately from the declarations in `testing.suites`. */
fun TestingExtension.executions(action: Action<ProjectTestExecutions>) {
  val extensions = (this as ExtensionAware).extensions
  check(extensions.findByType(ProjectTestExecutions::class.java) == null) {
    "Declare one testing.executions block per project"
  }
  val executions = ProjectTestExecutions()
  extensions.add("testExecutionSelectors", executions)
  action.execute(executions)
  executions.configure(suites)
}

@DslMarker
annotation class TestExecutionsDsl

@TestExecutionsDsl
class ProjectTestExecutions internal constructor() {
  private val selectors = mutableListOf<Pair<Set<String>?, SuiteTestExecutions>>()

  fun allSuites(action: Action<SuiteTestExecutions>) = select(null, action)

  fun suite(name: String, action: Action<SuiteTestExecutions>) = suites(name, action = action)

  fun suites(vararg names: String, action: Action<SuiteTestExecutions>) {
    require(names.isNotEmpty()) { "Specify at least one test suite or use allSuites" }
    select(names.toSet(), action)
  }

  private fun select(names: Set<String>?, action: Action<SuiteTestExecutions>) {
    selectors.add(names to SuiteTestExecutions().also { action.execute(it) })
  }

  internal fun configure(suites: PolymorphicDomainObjectContainer<TestSuite>) {
    val jvmSuites = suites.withType(JvmTestSuite::class.java)
    val namedPlans = selectors.flatMap { it.first.orEmpty() }.distinct().associateWith { name ->
      require(name in suites.names) { "Test suite '$name' does not exist" }
      try {
        suites.named(name, JvmTestSuite::class.java)
      } catch (e: InvalidUserDataException) {
        throw IllegalArgumentException("Test suite '$name' is not a JVM test suite", e)
      }
      planFor(name)
    }
    // Unnamed suites, including future registrations, match only the allSuites selectors.
    val allSuitesPlan = if (selectors.any { it.first == null }) planFor(null) else null
    jvmSuites.configureEach {
      val plan = namedPlans[name] ?: allSuitesPlan
      if (plan != null) {
        executions { plan.applyTo(this) }
      }
    }
  }

  private fun planFor(name: String?): ExecutionPlan {
    val plan = ExecutionPlan(name?.let { "test suite '$it'" } ?: "allSuites")
    selectors.forEach { (names, selector) ->
      if (names == null || name in names) {
        selector.collectInto(plan)
      }
    }
    return plan
  }
}

@TestExecutionsDsl
class SuiteTestExecutions internal constructor() {
  private val declarations = mutableListOf<ExecutionPlan.() -> Unit>()

  /** Maximum Java version for the selected suites' default executions and variants. */
  var maxJavaVersion: JavaVersion? = null
    set(value) {
      field = value
      declarations.add { maxJavaVersion = value }
    }

  fun allExecutions(action: Action<Test>) {
    declarations.add { addCommon(action) }
  }

  fun defaultExecution(action: Action<Test>) {
    declarations.add { addDefault(action) }
  }

  fun execution(suffix: String, action: Action<Test>) {
    declarations.add { addVariant(suffix, action) }
  }

  internal fun collectInto(plan: ExecutionPlan) {
    declarations.forEach { it(plan) }
  }
}

internal class ExecutionPlan(private val selection: String) {
  var maxJavaVersion: JavaVersion? = null
  private val common = mutableListOf<Action<Test>>()
  private val defaultOnly = mutableListOf<Action<Test>>()
  private val variants = linkedMapOf<String, Action<Test>>()

  fun addCommon(action: Action<Test>) {
    check(defaultOnly.isEmpty() && variants.isEmpty()) {
      "Declare allExecutions before defaultExecution or execution for $selection"
    }
    common.add(action)
  }

  fun addDefault(action: Action<Test>) {
    defaultOnly.add(action)
  }

  fun addVariant(suffix: String, action: Action<Test>) {
    require(suffix.isNotBlank()) { "An execution variant needs a non-empty suffix" }
    require(suffix !in variants) { "Execution variant '$suffix' is already registered for $selection" }
    variants[suffix] = action
  }

  fun applyTo(suite: TestSuiteExecutions) {
    suite.maxJavaVersion = maxJavaVersion
    common.forEach(suite::configureEach)
    defaultOnly.forEach(suite::configureDefault)
    variants.forEach(suite::register)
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
    suiteNames.forEach { suiteName ->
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
  private var configured = false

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
    check(!configured) { "Declare one executions block per suite" }
    configured = true
    action.execute(this)

    val plugin = project.plugins.getPlugin(TestSuiteExecutionsPlugin::class.java)
    includeInCheck()
    suite.targets.configureEach {
      testTask.configure {
        common.forEach { it.execute(this) }
        defaultOnly.forEach { it.execute(this) }
      }
    }
    variants.forEach { (suffix, variant) ->
      val taskName = suite.name + suffix
      plugin.registerVariant(suite, taskName)
      val task = project.tasks.register(taskName, Test::class.java) {
        testClassesDirs = suite.sources.output.classesDirs
        classpath = suite.sources.runtimeClasspath
        common.forEach { it.execute(this) }
        variant.execute(this)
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
