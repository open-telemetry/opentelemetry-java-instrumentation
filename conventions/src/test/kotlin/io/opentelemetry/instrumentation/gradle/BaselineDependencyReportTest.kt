/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.gradle

import java.nio.file.Path
import java.util.jar.JarOutputStream
import kotlin.io.path.createDirectories
import kotlin.io.path.fileSize
import kotlin.io.path.outputStream
import kotlin.io.path.writeText
import org.assertj.core.api.Assertions.assertThat
import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class BaselineDependencyReportTest {
  @Test
  fun `reports baseline artifacts and incomplete suites without failing the build`(@TempDir dir: Path) {
    val repo = dir.resolve("repo")
    publishJar(repo, "example", "library", "1.0")
    publishJar(repo, "example", "library", "2.0")
    publishPom(repo, "example", "unavailable", "1.0")
    publishRedirect(repo, "1.0", "1.0")
    publishRedirect(repo, "2.0", "2.1")
    publishRedirect(repo, "3.0", "3.0", withJar = false)
    publishJar(repo, "junit", "junit", "4.13.2")
    val projects = listOf("broken", "upgraded", "fixture", "matching", "missing", "redirected", "redirectedUpgrade", "metadataOnly")
    dir.resolve("settings.gradle").writeText(
      """
      rootProject.name = 'baseline-report'
      include ${projects.joinToString { "'$it'" }}
      """.trimIndent()
    )
    projects.forEach { dir.resolve(it).createDirectories() }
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
      project(':broken') {
        apply plugin: 'io.opentelemetry.instrumentation.base'
        dependencies { library 'example:unavailable:1.0' }
      }
      [project(':redirected'), project(':redirectedUpgrade')].each {
        it.apply plugin: 'io.opentelemetry.instrumentation.base'
        it.dependencies.add('library', 'example:multiplatform:1.0')
      }
      project(':redirectedUpgrade') {
        dependencies { testImplementation 'example:multiplatform:2.0' }
      }
      project(':metadataOnly') {
        apply plugin: 'io.opentelemetry.instrumentation.base'
        dependencies { library 'example:multiplatform:3.0' }
      }
      """.trimIndent()
    )

    val runner = GradleRunner.create()
      .withProjectDir(dir.toFile())
      .withPluginClasspath()
      .withArguments("reportTestDependencyBaseline", "--configuration-cache", "--offline", "--max-workers=1")

    val first = runner.build()
    val reused = runner.build()
    assertThat(reused.output).contains("Reusing configuration cache.")
    for (result in listOf(first, reused)) {
      assertThat(result.output).contains(
        ":broken [test]: baseline report incomplete",
        "Could not find unavailable-1.0.jar",
        ":upgraded [test]: expected example:library:1.0, selected example:library:2.0",
        ":matching [baselineTest]: baseline matches example:library:1.0",
        ":missing [baselineTest]: expected example:library:1.0, selected <missing>",
        ":redirected [test]: baseline matches example:multiplatform:1.0",
        ":redirectedUpgrade [test]: expected example:multiplatform:1.0, selected example:multiplatform:2.1",
        ":metadataOnly [test]: expected example:multiplatform:3.0, selected <missing>",
      ).doesNotContain(":broken [test]: expected", ":broken [test]: baseline matches")
      assertThat(result.tasks.map { it.path }).containsExactlyInAnyOrderElementsOf(
        projects.filter { it != "fixture" }.map { ":$it:reportTestDependencyBaseline" },
      )
    }
  }

  private fun publishJar(repo: Path, group: String, artifact: String, version: String) {
    val directory = publishPom(repo, group, artifact, version)
    JarOutputStream(directory.resolve("$artifact-$version.jar").outputStream()).close()
  }

  private fun publishPom(repo: Path, group: String, artifact: String, version: String, withMetadata: Boolean = false): Path {
    val directory = repo.resolve("${group.replace('.', '/')}/$artifact/$version").createDirectories()
    directory.resolve("$artifact-$version.pom").writeText(
      """
      <project>
        ${if (withMetadata) "<!-- do_not_remove: published-with-gradle-metadata -->" else ""}
        <modelVersion>4.0.0</modelVersion>
        <groupId>$group</groupId>
        <artifactId>$artifact</artifactId>
        <version>$version</version>
      </project>
      """.trimIndent()
    )
    return directory
  }

  private fun publishRedirect(repo: Path, version: String, runtimeVersion: String, withJar: Boolean = true) {
    val declared = publishPom(repo, "example", "multiplatform", version, withMetadata = true)
    val runtime = publishPom(repo, "example", "platform-runtime", runtimeVersion, withMetadata = true)
    val runtimeFile = "platform-runtime-$runtimeVersion"
    val files = if (withJar) {
      val jar = runtime.resolve("$runtimeFile.jar")
      JarOutputStream(jar.outputStream()).close()
      """[{"name": "$runtimeFile.jar", "url": "$runtimeFile.jar", "size": ${jar.fileSize()}}]"""
    } else {
      "[]"
    }
    val attributes = """
      "org.gradle.category": "library",
      "org.gradle.libraryelements": "jar",
      "org.gradle.usage": "java-runtime"
    """.trimIndent()
    declared.resolve("multiplatform-$version.module").writeText(
      """
      {
        "formatVersion": "1.1",
        "component": {"group": "example", "module": "multiplatform", "version": "$version"},
        "variants": [{
          "name": "jvmRuntimeElements",
          "attributes": {$attributes},
          "available-at": {
            "url": "../../platform-runtime/$runtimeVersion/$runtimeFile.module",
            "group": "example", "module": "platform-runtime", "version": "$runtimeVersion"
          }
        }]
      }
      """.trimIndent()
    )
    runtime.resolve("$runtimeFile.module").writeText(
      """
      {
        "formatVersion": "1.1",
        "component": {
          "url": "../../multiplatform/$version/multiplatform-$version.module",
          "group": "example", "module": "multiplatform", "version": "$version"
        },
        "variants": [{
          "name": "jvmRuntimeElements",
          "attributes": {$attributes},
          "files": $files
        }]
      }
      """.trimIndent()
    )
  }
}
