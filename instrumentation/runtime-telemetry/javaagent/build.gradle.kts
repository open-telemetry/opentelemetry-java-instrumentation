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

val runtimeTelemetryJar = tasks.jar.flatMap { it.archiveFile }

testing.suites {
  unitTests {
    dependencies {
      implementation("org.springframework:spring-webmvc:3.1.0.RELEASE")
    }
  }

  executions("unitTests") {
    configureEach {
      inputs.file(runtimeTelemetryJar)
        .withPropertyName("runtimeTelemetryJar")
        .withPathSensitivity(PathSensitivity.NONE)
      inputs.files(testWebApp)
        .withPropertyName("testWebApp")
        .withPathSensitivity(PathSensitivity.NONE)

      val testAppWarPath = testWebApp.elements.map { it.single().asFile.absolutePath }
      jvmArgumentProviders += CommandLineArgumentProvider {
        listOf(
          "-DruntimeTelemetryJar=${runtimeTelemetryJar.get().asFile.absolutePath}",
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
