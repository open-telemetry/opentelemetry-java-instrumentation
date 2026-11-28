/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.gradle

import org.gradle.api.Project
import org.gradle.api.provider.Property
import java.util.Collections.unmodifiableSet
import java.util.function.Predicate

abstract class OtelBomExtension {
  abstract val projectFilter: Property<Predicate<Project>>
  private val mutableAdditionalDependencies: MutableSet<String> = hashSetOf()
  val additionalDependencies: Set<String> = unmodifiableSet(mutableAdditionalDependencies)

  fun addExtra(groupId: String, artifactId: String, version: String) {
    mutableAdditionalDependencies.add(groupId + ":" + artifactId + ":" + version)
  }
}
