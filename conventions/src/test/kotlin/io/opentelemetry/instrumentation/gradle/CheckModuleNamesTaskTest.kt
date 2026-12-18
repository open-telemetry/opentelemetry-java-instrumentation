/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.gradle

import org.assertj.core.api.Assertions.assertThatThrownBy
import org.gradle.api.GradleException
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Test

class CheckModuleNamesTaskTest {
  private val task = ProjectBuilder.builder().build().tasks
    .register("checkModuleNames", CheckModuleNamesTask::class.java).get()

  @Test
  fun `rejects missing invalid and duplicate names`() {
    task.moduleNames.set(
      mapOf(
        ":missing" to "",
        ":bad" to "io.opentelemetry.class",
        ":first" to "io.opentelemetry.example",
        ":second" to "io.opentelemetry.example"
      )
    )

    assertThatThrownBy { task.checkModuleNames() }
      .isInstanceOf(GradleException::class.java)
      .hasMessageContaining(":missing: missing otelJava.moduleName")
      .hasMessageContaining(":bad: ")
      .hasMessageContaining("io.opentelemetry.class")
      .hasMessageContaining("Duplicate automatic module name 'io.opentelemetry.example': :first, :second")
  }
}
