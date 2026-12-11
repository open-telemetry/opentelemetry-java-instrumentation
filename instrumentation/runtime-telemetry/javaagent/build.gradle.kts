import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig

plugins {
  id("otel.javaagent-instrumentation")
}

dependencies {
  implementation(project(":instrumentation:runtime-telemetry:library"))

  compileOnly("io.opentelemetry:opentelemetry-sdk-extension-autoconfigure")
  compileOnly("io.opentelemetry:opentelemetry-api-incubator")

  // used to verify jar analyzer package events
  testImplementation("commons-io:commons-io")
}

testing.suites {
  executions("test") {
    register("CaptureGcCause") {
      filter {
        includeTestsMatching("*JmxRuntimeMetricsTest")
      }
      telemetryConfig("otel.instrumentation.runtime-telemetry.capture-gc-cause", "true")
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
