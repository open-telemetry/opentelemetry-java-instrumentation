import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
}

val testWebApp = configurations.create("testWebApp") {
  isCanBeConsumed = false
  isCanBeResolved = true
}

dependencies {
  implementation(project(":instrumentation:runtime-telemetry:library"))

  compileOnly("io.opentelemetry:opentelemetry-sdk-extension-autoconfigure")
  compileOnly("io.opentelemetry:opentelemetry-api-incubator")

  // used to verify jar analyzer package events
  testImplementation("commons-io:commons-io")

  testWebApp(project(":instrumentation:runtime-telemetry:test-webapp", configuration = "testWebApp"))
}

testing.suites {
  unitTests {
    dependencies {
      implementation("org.springframework:spring-webmvc:3.1.0.RELEASE")
    }
  }

  executions("unitTests") {
    configureEach {
      val runtimeTelemetryJar = tasks.jar.flatMap { it.archiveFile }
      inputs.file(runtimeTelemetryJar)
        .withPropertyName("runtimeTelemetryJar")
        .withPathSensitivity(PathSensitivity.NAME_ONLY)
      inputs.files(testWebApp)
        .withPropertyName("testWebApp")
        .withPathSensitivity(PathSensitivity.NAME_ONLY)

      val runtimeTelemetryJarPath = runtimeTelemetryJar.map { it.asFile.absolutePath }
      val testAppWarPath = testWebApp.elements.map { it.single().asFile.absolutePath }
      jvmArgumentProviders += CommandLineArgumentProvider {
        listOf(
          "-DruntimeTelemetryJar=${runtimeTelemetryJarPath.get()}",
          "-DdummyAppWar=${testAppWarPath.get()}",
        )
      }
    }
  }
}

tasks {
  test {
    jvmArgs(
      "-Dotel.instrumentation.runtime-telemetry.experimental.package-emitter.enabled=true",
      "-Dotel.instrumentation.runtime-telemetry.experimental.package-emitter.jars-per-second=100",
    )
  }
}
