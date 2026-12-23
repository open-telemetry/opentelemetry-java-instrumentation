/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.artifacts.ExternalModuleDependency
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
  abstract val selectedCoordinates: SetProperty<String>

  @TaskAction
  fun report() {
    val expected = expectedCoordinates.get()
    if (expected.isEmpty()) return

    val selected = selectedCoordinates.get().groupBy { it.substringBeforeLast(':') }
    val label = "${instrumentationProject.get()} [${baselineSuite.get()}]"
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

internal fun ExternalModuleDependency.fixedCoordinate(): String? {
  val group = group ?: return null
  val version = versionConstraint.strictVersion.ifEmpty { versionConstraint.requiredVersion }
  if (version.isEmpty() || version.endsWith('+') || version.startsWith("latest.") ||
    version.first() in "[](") {
    return null
  }
  return "$group:$name:$version"
}
