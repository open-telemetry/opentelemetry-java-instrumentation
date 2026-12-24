/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.artifacts.ArtifactCollection
import org.gradle.api.artifacts.ExternalModuleDependency
import org.gradle.api.artifacts.ResolvableDependencies
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

abstract class TestDependencyBaseline {
  abstract val suite: Property<String>
}

@DisableCachingByDefault(because = "The report is printed to the console")
abstract class BaselineDependencyReport : DefaultTask() {
  @get:Input
  abstract val instrumentationProject: Property<String>

  @get:Input
  abstract val baselineSuite: Property<String>

  @get:Input
  abstract val expectedCoordinates: SetProperty<String>

  @get:Input
  abstract val artifactAliases: MapProperty<String, Set<String>>

  private lateinit var runtimeArtifacts: ArtifactCollection

  internal fun useRuntimeArtifacts(incoming: ResolvableDependencies, expectedModules: Set<String>) {
    val aliases = artifactAliases
    aliases.set(project.providers.provider {
      baselineArtifactAliases(incoming.resolutionResult.allComponents, expectedModules)
    })
    aliases.finalizeValueOnRead()
    runtimeArtifacts = incoming.artifactView {
      lenient(true)
      componentFilter {
        it is ModuleComponentIdentifier &&
          ("${it.group}:${it.module}" in expectedModules || it.coordinate() in aliases.get())
      }
    }.artifacts
  }

  @TaskAction
  fun report() {
    val expected = expectedCoordinates.get()
    if (expected.isEmpty()) return

    val label = "${instrumentationProject.get()} [${baselineSuite.get()}]"
    val artifacts = runtimeArtifacts
    val failures = artifacts.failures
    if (failures.isNotEmpty()) {
      logger.lifecycle("$label: baseline report incomplete")
      failures.map { it.message ?: it.toString() }.toSortedSet().forEach { logger.lifecycle("  $it") }
      return
    }

    val aliases = artifactAliases.get()
    val selected = buildSet {
      for (artifact in artifacts) {
        val id = artifact.id.componentIdentifier as? ModuleComponentIdentifier ?: continue
        val coordinate = id.coordinate()
        add(coordinate)
        if (artifact.file.extension == "jar") {
          for (module in aliases[coordinate].orEmpty()) {
            add("$module:${id.version}")
          }
        }
      }
    }.groupBy { it.substringBeforeLast(':') }
    var drift = false
    for (coordinate in expected.sorted()) {
      val matches = selected[coordinate.substringBeforeLast(':')].orEmpty()
      if (coordinate !in matches) {
        drift = true
        val actual = if (matches.isEmpty()) "<missing>" else matches.sorted().joinToString()
        logger.lifecycle("$label: expected $coordinate, selected $actual")
      }
    }
    if (!drift) {
      logger.lifecycle("$label: baseline matches ${expected.sorted().joinToString()}")
    }
  }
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
