/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.gradle

import java.lang.module.ModuleDescriptor
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.provider.MapProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction

abstract class CheckModuleNamesTask : DefaultTask() {
  @get:Input
  abstract val moduleNames: MapProperty<String, String>

  @TaskAction
  fun checkModuleNames() {
    val pathsByName = mutableMapOf<String, MutableList<String>>()
    val problems = mutableListOf<String>()
    moduleNames.get().toSortedMap().forEach { (path, name) ->
      if (name.isBlank()) {
        problems += "$path: missing otelJava.moduleName"
      } else {
        try {
          ModuleDescriptor.newAutomaticModule(name)
          pathsByName.getOrPut(name) { mutableListOf() }.add(path)
        } catch (e: IllegalArgumentException) {
          problems += "$path: ${e.message}"
        }
      }
    }
    pathsByName.forEach { (name, paths) ->
      if (paths.size > 1) {
        problems += "Duplicate automatic module name '$name': ${paths.joinToString()}"
      }
    }
    if (problems.isNotEmpty()) {
      throw GradleException(problems.joinToString("\n", prefix = "Invalid automatic module names:\n"))
    }
  }
}
