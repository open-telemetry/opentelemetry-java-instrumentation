/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.gradle

import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.testing.Test
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.jvm.toolchain.JavaToolchainService
import org.gradle.jvm.toolchain.JvmImplementation
import org.gradle.kotlin.dsl.the
import org.gradle.kotlin.dsl.withType

abstract class OtelJavaExtension {
  abstract val moduleName: Property<String>

  abstract val minJavaVersionSupported: Property<JavaVersion>

  abstract val maxJavaVersionForTests: Property<JavaVersion>

  // Extra packages added to Import-Package as optional imports (resolution:=optional), typically
  // corresponding to compileOnly dependencies that are not present at runtime in an OSGi container.
  // Only consulted by modules that apply otel.osgi-conventions.
  abstract val osgiOptionalPackages: ListProperty<String>

  // Explicit Import-Package clauses (raw bnd syntax, e.g. an explicit version range or
  // resolution:=optional) inserted ahead of the wildcard imports. Use to widen or relax the version
  // ranges bnd infers from compile-time dependencies, or to make a specific package optional. Only
  // consulted by modules that apply otel.osgi-conventions.
  abstract val osgiImportPackages: ListProperty<String>

  init {
    minJavaVersionSupported.convention(JavaVersion.VERSION_1_8)
    osgiOptionalPackages.convention(emptyList())
    osgiImportPackages.convention(emptyList())
  }
}

internal fun Project.configureTestJavaVersions(
  repositoryDefaultJavaToolchainVersion: JavaVersion,
  javaToolchains: JavaToolchainService,
) {
  afterEvaluate {
    val otelJava = the<OtelJavaExtension>()
    val otelProps = the<OtelPropsExtension>()
    val testJavaVersion = otelProps.testJavaVersion
    val useJ9 = otelProps.testJavaVM == "openj9"
    val testSuiteExecutions = plugins.getPlugin(TestSuiteExecutionsPlugin::class.java)
    tasks.withType<Test>().configureEach {
      val maxJavaVersion =
        testSuiteExecutions.maxJavaVersionFor(this, otelJava.maxJavaVersionForTests.orNull)
      if (testJavaVersion != null) {
        javaLauncher.set(
          javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(testJavaVersion.majorVersion))
            implementation.set(if (useJ9) JvmImplementation.J9 else JvmImplementation.VENDOR_SPECIFIC)
          }
        )
        isEnabled =
          isEnabled &&
          testJavaVersion >= otelJava.minJavaVersionSupported.get() &&
          (maxJavaVersion == null || testJavaVersion <= maxJavaVersion)
      } else if (maxJavaVersion != null && maxJavaVersion < repositoryDefaultJavaToolchainVersion) {
        // Tests capped below the repository default use their maximum supported test version,
        // so commands like `./gradlew check` can cover all projects.
        javaLauncher.set(
          javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(maxJavaVersion.majorVersion))
          }
        )
      }
    }
  }
}
