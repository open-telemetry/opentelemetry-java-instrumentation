/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.gradle

import java.nio.file.Path
import java.util.jar.JarOutputStream
import kotlin.io.path.createDirectories
import kotlin.io.path.outputStream
import kotlin.io.path.writeText
import org.assertj.core.api.Assertions.assertThat
import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class BaselineDependencyReportTest {
  @Test
  fun `reports transitive upgrades and missing artifacts without rejecting a dedicated baseline`(@TempDir dir: Path) {
    val repo = dir.resolve("repo")
    publishJar(repo, "example", "library", "1.0")
    publishJar(repo, "example", "library", "2.0")
    publishJar(repo, "junit", "junit", "4.13.2")
    dir.resolve("settings.gradle").writeText(
      """
      rootProject.name = 'baseline-report'
      include 'upgraded', 'fixture', 'matching', 'missing'
      """.trimIndent()
    )
    listOf("upgraded", "fixture", "matching", "missing").forEach { dir.resolve(it).createDirectories() }
    dir.resolve("build.gradle").writeText(
      """
      plugins {
        id 'io.opentelemetry.instrumentation.base' apply false
      }

      subprojects {
        repositories { maven { url = rootProject.file('repo') } }
      }
      project(':fixture') {
        apply plugin: 'java-library'
        dependencies { api 'example:library:2.0' }
      }
      [project(':upgraded'), project(':matching'), project(':missing')].each {
        it.apply plugin: 'io.opentelemetry.instrumentation.base'
        it.dependencies.add('library', 'example:library:1.0')
        it.dependencies.add('testImplementation', it.dependencies.project(path: ':fixture'))
      }
      project(':matching') {
        testDependencyBaseline { suite.set('baselineTest') }
        testing.suites.register('baselineTest', JvmTestSuite) {
          useJUnit('4.13.2')
          dependencies { implementation 'example:library:1.0' }
        }
      }
      project(':missing') {
        testDependencyBaseline { suite.set('baselineTest') }
        testing.suites.register('baselineTest', JvmTestSuite) {
          useJUnit('4.13.2')
        }
      }
      """.trimIndent()
    )

    val result = GradleRunner.create()
      .withProjectDir(dir.toFile())
      .withPluginClasspath()
      .withArguments("reportTestDependencyBaseline", "--configuration-cache", "--offline", "--max-workers=1")
      .build()

    assertThat(result.output).contains(
      ":upgraded [test]: expected example:library:1.0, selected example:library:2.0",
      ":matching [baselineTest]: baseline matches example:library:1.0",
      ":missing [baselineTest]: expected example:library:1.0, selected <missing>",
    )
    assertThat(result.tasks.map { it.path }).containsExactlyInAnyOrder(
      ":upgraded:reportTestDependencyBaseline",
      ":matching:reportTestDependencyBaseline",
      ":missing:reportTestDependencyBaseline",
    )
  }

  private fun publishJar(repo: Path, group: String, artifact: String, version: String) {
    val directory = repo.resolve("${group.replace('.', '/')}/$artifact/$version").createDirectories()
    directory.resolve("$artifact-$version.pom").writeText(
      """
      <project>
        <modelVersion>4.0.0</modelVersion>
        <groupId>$group</groupId>
        <artifactId>$artifact</artifactId>
        <version>$version</version>
      </project>
      """.trimIndent()
    )
    JarOutputStream(directory.resolve("$artifact-$version.jar").outputStream()).close()
  }
}
