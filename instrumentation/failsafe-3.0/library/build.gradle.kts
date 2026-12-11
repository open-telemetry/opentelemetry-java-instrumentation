import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.library-instrumentation")
}

dependencies {
  library("dev.failsafe:failsafe:3.0.1")
}

testing.suites {
  executions("test") {
    register("Experimental") {
      systemProperty("test.emitExperimentalMetrics", "true")
      systemProperty("metadataConfig", "FailsafeTelemetryBuilder.setEmitExperimentalMetrics(true)")
    }
  }
}
