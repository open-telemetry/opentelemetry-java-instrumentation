import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.library-instrumentation")
  id("otel.nullaway-conventions")
}

dependencies {
  library("org.apache.iceberg:iceberg-core:1.8.1")
  testImplementation(project(":instrumentation:iceberg-1.8:testing"))
  implementation("io.opentelemetry:opentelemetry-api-incubator")
}

otelJava {
  minJavaVersionSupported.set(JavaVersion.VERSION_11)
}

testing.suites {
  executions("test") {
    register("Experimental") {
      systemProperty("test.emitExperimentalMetrics", "true")
      systemProperty("metadataConfig", "IcebergTelemetryBuilder.setEmitExperimentalMetrics(true)")
    }
  }
}
