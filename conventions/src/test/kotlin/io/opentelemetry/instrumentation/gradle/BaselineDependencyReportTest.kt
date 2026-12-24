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
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class BaselineDependencyReportTest {
  @Test
  fun `reports baseline diagnostics and enforces baselines in check`(@TempDir dir: Path) {
    val repo = dir.resolve("repo")
    val versions = listOf(
      "1.0.0", "1.0.7", "1.1.0", "2.0.0",
      "1.0.0-RC1", "1.0.0-RC2", "1.0.0.Final", "1.0.7.Final", "1.0.0.1", "1.0.7.1",
    )
    for (version in versions) {
      publishJar(repo, "example", "library", version)
    }
    publishJar(repo, "example", "other", "1.0")
    publishPom(repo, "example", "unavailable", "1.0")
    publishRedirect(repo, "1.0", "1.0")
    publishRedirect(repo, "2.0", "2.1")
    publishRedirect(repo, "3.0", "3.0", withJar = false)
    publishJar(repo, "junit", "junit", "4.13.2")
    val projects = listOf(
      "broken", "minor", "major", "qualifierChanged", "qualifiedPatch", "fourPart", "matching",
      "missing", "empty", "patch", "redirected", "redirectedUpgrade", "metadataOnly",
    )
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
        apply plugin: 'io.opentelemetry.instrumentation.base'
      }
      [minor: '1.1.0', major: '2.0.0', patch: '1.0.7'].each { name, version ->
        project(":${'$'}name") {
          dependencies {
            library 'example:library:1.0.0'
            testImplementation "example:library:${'$'}version"
          }
        }
      }
      [
        qualifierChanged: ['1.0.0-RC1', '1.0.0-RC2'],
        qualifiedPatch: ['1.0.0.Final', '1.0.7.Final'],
        fourPart: ['1.0.0.1', '1.0.7.1'],
      ].each { name, versions ->
        project(":${'$'}name") {
          dependencies {
            library "example:library:${'$'}{versions[0]}"
            testImplementation "example:library:${'$'}{versions[1]}"
          }
        }
      }
      project(':matching') {
        dependencies {
          library 'example:library:1.0.0'
          library 'example:other:1.0'
          testImplementation 'example:library:2.0.0'
        }
        testing.suites.register('versionTest', JvmTestSuite) {
          useJUnit('4.13.2')
          dependencies { implementation 'example:library:1.0.0' }
        }
        testing.suites.register('filteredTest', JvmTestSuite) {
          useJUnit('4.13.2')
          sources.java.exclude('**/Filtered.java')
          dependencies { implementation 'example:other:1.0' }
        }
      }
      project(':missing') {
        dependencies { library 'example:library:1.0.0' }
        testing.suites.register('versionTest', JvmTestSuite) { useJUnit('4.13.2') }
      }
      project(':empty') {
        dependencies { library 'example:unavailable:1.0' }
      }
      project(':broken') {
        dependencies {
          library 'example:unavailable:1.0'
          library 'example:other:1.0'
        }
        testing.suites.register('versionTest', JvmTestSuite) {
          useJUnit('4.13.2')
          dependencies { implementation 'example:other:1.0' }
        }
      }
      ['redirected', 'redirectedUpgrade'].each { name ->
        project(":${'$'}name") { dependencies { library 'example:multiplatform:1.0' } }
      }
      project(':redirectedUpgrade') {
        dependencies { testImplementation 'example:multiplatform:2.0' }
      }
      project(':metadataOnly') {
        dependencies { library 'example:multiplatform:3.0' }
      }
      """.trimIndent()
    )
    (projects - setOf("empty", "missing")).forEach { writeSource(dir, it, "test") }
    listOf("broken", "matching", "missing").forEach { writeSource(dir, it, "versionTest") }
    writeSource(dir, "matching", "filteredTest", "Filtered")
    dir.resolve("empty/src/test/resources").createDirectories().resolve("Fixture.java").writeText("class Fixture {}")

    val options = listOf("--configuration-cache", "--offline", "--max-workers=1")
    val report = "reportTestDependencyBaseline"
    val verify = "verifyTestDependencyBaseline"
    val runner = GradleRunner.create()
      .withProjectDir(dir.toFile())
      .withPluginClasspath()
      .withArguments(listOf(report) + options)

    val first = runner.build()
    val reused = runner.build()
    assertThat(reused.output).contains("Reusing configuration cache.")
    for (result in listOf(first, reused)) {
      assertThat(result.output).contains(
        ":broken [test]: baseline report incomplete",
        "Could not find unavailable-1.0.jar",
        ":broken: baseline inconclusive for example:unavailable:1.0",
        ":broken: baseline matches example:other:1.0 in versionTest",
        ":minor: expected example:library:1.0.0, selected test=example:library:1.1.0",
        ":major: expected example:library:1.0.0, selected test=example:library:2.0.0",
        ":patch: baseline matches example:library:1.0.0 in test",
        ":qualifierChanged: expected example:library:1.0.0-RC1, selected test=example:library:1.0.0-RC2",
        ":qualifiedPatch: baseline matches example:library:1.0.0.Final in test",
        ":fourPart: expected example:library:1.0.0.1, selected test=example:library:1.0.7.1",
        ":matching: baseline matches example:library:1.0.0 in versionTest",
        ":matching: baseline matches example:other:1.0 in test",
        ":missing: expected example:library:1.0.0, selected <missing>",
        ":empty: expected example:unavailable:1.0, selected <missing>; no JVM test suites with sources",
        ":redirected: baseline matches example:multiplatform:1.0 in test",
        ":redirectedUpgrade: expected example:multiplatform:1.0, selected test=example:multiplatform:2.1",
        ":metadataOnly: expected example:multiplatform:3.0, selected <missing>",
      ).doesNotContain(":broken: expected", "filteredTest", ":empty [test]")
      assertThat(result.tasks.map { it.path }).containsExactlyInAnyOrderElementsOf(
        projects.map { ":$it:$report" },
      )
    }

    val checkOptions = options + listOf("-x", "test")
    val failed = runner.withArguments(
      listOf(":minor:check", ":missing:check", ":broken:check", "--continue") + checkOptions,
    ).buildAndFail()
    for (project in listOf("minor", "missing", "broken")) {
      assertThat(failed.task(":$project:$verify")?.outcome).isEqualTo(TaskOutcome.FAILED)
    }
    assertThat(failed.output).contains(
      ":minor: expected example:library:1.0.0, selected test=example:library:1.1.0",
      ":missing: expected example:library:1.0.0, selected <missing>",
      ":broken [test]: baseline report incomplete",
      "Could not find unavailable-1.0.jar",
      ":broken: baseline inconclusive for example:unavailable:1.0",
    ).doesNotContain(":broken: expected")

    writeSource(dir, "missing", "test")
    assertThat(runner.withArguments(listOf(report) + options).build().output)
      .contains(":missing: baseline matches example:library:1.0.0 in test")

    val passed = runner.withArguments(listOf(":matching:check", ":patch:check", ":redirected:check") + checkOptions).build()
    for (project in listOf("matching", "patch", "redirected")) {
      assertThat(passed.task(":$project:$verify")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
    }
    assertThat(passed.tasks.map { it.path }).noneMatch { it.endsWith(":$report") }

    val latest = runner.withArguments(
      listOf(report, ":minor:check", "-PtestLatestDeps=true", "-PresolveLatestDeps=true") + checkOptions,
    ).build()
    assertThat(latest.tasks.filter { it.path.endsWith(":$report") }.map { it.outcome }).containsOnly(TaskOutcome.SKIPPED)
    assertThat(latest.tasks.map { it.path }).noneMatch { it.endsWith(":$verify") }
    assertThat(latest.output).doesNotContain("baseline matches", "baseline report incomplete", "baseline inconclusive")
  }

  private fun writeSource(dir: Path, project: String, suite: String, name: String = "Sample") {
    dir.resolve("$project/src/$suite/java").createDirectories()
      .resolve("$name.java").writeText("class $name {}")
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
