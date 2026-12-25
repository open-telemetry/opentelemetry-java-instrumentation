/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.artifacts.ArtifactCollection
import org.gradle.api.artifacts.ExternalModuleDependency
import org.gradle.api.artifacts.ResolvableDependencies
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.logging.LogLevel
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.mapProperty
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(because = "The report is printed to the console")
abstract class BaselineDependencyReport : DefaultTask() {
  @get:Input
  abstract val instrumentationProject: Property<String>

  @get:Input
  abstract val expectedCoordinates: SetProperty<String>

  @get:Input
  abstract val failOnDrift: Property<Boolean>

  private val suites = sortedMapOf<String, SuiteRuntime>()

  internal fun useRuntimeArtifacts(suite: String, incoming: ResolvableDependencies, expectedModules: Set<String>) {
    val aliases = project.objects.mapProperty<String, Set<String>>()
    aliases.set(project.providers.provider {
      baselineArtifactAliases(incoming.resolutionResult.allComponents, expectedModules)
    })
    aliases.finalizeValueOnRead()
    val artifacts = incoming.artifactView {
      lenient(true)
      componentFilter {
        it is ModuleComponentIdentifier &&
          ("${it.group}:${it.module}" in expectedModules || it.coordinate() in aliases.get())
      }
    }.artifacts
    suites[suite] = SuiteRuntime(artifacts, aliases)
  }

  @TaskAction
  fun report() {
    val expected = expectedCoordinates.get()
    if (expected.isEmpty()) return

    val label = instrumentationProject.get()
    val enforce = failOnDrift.get()
    val matchLogLevel = if (enforce) LogLevel.INFO else LogLevel.LIFECYCLE
    val selectedBySuite = mutableMapOf<String, Map<String, List<String>>>()
    val incomplete = mutableListOf<String>()
    for ((suite, runtime) in suites) {
      val failures = runtime.artifacts.failures
      if (failures.isNotEmpty()) {
        incomplete.add(suite)
        logger.lifecycle("$label [$suite]: baseline report incomplete")
        failures.map { it.message ?: it.toString() }.toSortedSet().forEach { logger.lifecycle("  $it") }
      } else {
        selectedBySuite[suite] = runtime.coordinatesByModule()
      }
    }

    var hasGap = false
    for (coordinate in expected.sorted()) {
      val module = coordinate.substringBeforeLast(':')
      val version = coordinate.substringAfterLast(':')
      val selected = selectedBySuite.mapValues { (_, modules) -> modules[module].orEmpty() }
      val matches = selected.filterValues { coordinates ->
        coordinates.any { sameBaselineVersion(version, it.substringAfterLast(':')) }
      }
      if (matches.isNotEmpty()) {
        logger.log(matchLogLevel, "$label: baseline matches $coordinate in ${matches.keys.joinToString()}")
        continue
      }

      val actual = selected.filterValues { it.isNotEmpty() }.entries
        .joinToString { (suite, coordinates) -> "$suite=${coordinates.sorted().joinToString()}" }
        .ifEmpty { "<missing>" }
      if (incomplete.isNotEmpty()) {
        logger.lifecycle("$label: baseline inconclusive for $coordinate, selected $actual; incomplete: ${incomplete.joinToString()}")
      } else {
        hasGap = true
        val noSuites = if (suites.isEmpty()) "; no JVM test suites with sources" else ""
        logger.lifecycle("$label: expected $coordinate, selected $actual$noSuites")
      }
    }

    if (enforce && (hasGap || incomplete.isNotEmpty())) {
      throw GradleException("Test dependency baseline verification failed for $label. See the diagnostics above.")
    }
  }
}

private class SuiteRuntime(
  val artifacts: ArtifactCollection,
  private val aliases: Provider<Map<String, Set<String>>>,
) {
  fun coordinatesByModule(): Map<String, List<String>> {
    val artifactAliases = aliases.get()
    return buildSet {
      for (artifact in artifacts) {
        val id = artifact.id.componentIdentifier as? ModuleComponentIdentifier ?: continue
        val coordinate = id.coordinate()
        add(coordinate)
        if (artifact.file.extension == "jar") {
          for (module in artifactAliases[coordinate].orEmpty()) {
            add("$module:${id.version}")
          }
        }
      }
    }.groupBy { it.substringBeforeLast(':') }
  }
}

private val patchVersion = Regex("""([0-9]+\.[0-9]+)\.[0-9]+([.-][A-Za-z][A-Za-z0-9]*(?:[.-][A-Za-z0-9]+)*)?""")

private fun sameBaselineVersion(expected: String, selected: String): Boolean {
  if (expected == selected) return true
  val (expectedLine, expectedQualifier) = patchVersion.matchEntire(expected)?.destructured ?: return false
  val (selectedLine, selectedQualifier) = patchVersion.matchEntire(selected)?.destructured ?: return false
  return expectedLine == selectedLine && expectedQualifier == selectedQualifier
}

// Map the artifact owner's selected coordinate to the declared modules whose variants point to it.
private fun baselineArtifactAliases(
  components: Set<ResolvedComponentResult>,
  expectedModules: Set<String>,
): Map<String, Set<String>> = buildMap<String, MutableSet<String>> {
  for (component in components) {
    val id = component.id as? ModuleComponentIdentifier ?: continue
    val module = "${id.group}:${id.module}"
    if (module !in expectedModules) continue

    for (variant in component.variants) {
      var external = variant.externalVariant.orElse(null) ?: continue
      while (external.externalVariant.isPresent) {
        external = external.externalVariant.get()
      }
      val owner = external.owner as? ModuleComponentIdentifier ?: continue
      getOrPut(owner.coordinate()) { mutableSetOf() }.add(module)
    }
  }
}

private fun ModuleComponentIdentifier.coordinate() = "$group:$module:$version"

internal fun ExternalModuleDependency.fixedCoordinate(): String? {
  val group = group ?: return null
  val version = versionConstraint.strictVersion.ifEmpty { versionConstraint.requiredVersion }
  if (version.isEmpty() || version.endsWith('+') || version.startsWith("latest.") ||
    version.first() in "[](") {
    return null
  }
  return "$group:$name:$version"
}
