import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig

plugins {
  id("otel.javaagent-instrumentation")
}

muzzle {
  pass {
    group.set("com.openai")
    module.set("openai-java")
    versions.set("[1.1.0,)")
    // TODO: assertInverse after completing instrumentation
  }
}

dependencies {
  implementation(project(":instrumentation:openai:openai-java-1.1:library"))

  testInstrumentation(project(":instrumentation:okhttp:okhttp-3.0:javaagent"))

  library("com.openai:openai-java:1.1.0")

  testImplementation(project(":instrumentation:openai:openai-java-1.1:testing"))
}

testing.executions {
  suite("test") {
    execution("CaptureMessageContent") {
      telemetryConfig("otel.instrumentation.genai.capture-message-content", "true")
    }
    execution("ExceptionSignalLogs") {
      telemetryConfig("otel.instrumentation.genai.capture-message-content", "true")
      telemetryConfig("otel.semconv.exception.signal.preview", "logs")
    }
  }
}
