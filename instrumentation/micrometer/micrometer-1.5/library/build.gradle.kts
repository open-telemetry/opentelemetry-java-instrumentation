plugins {
  id("otel.library-instrumentation")
}

otelJava.moduleName.set("io.opentelemetry.instrumentation.micrometer.v1_5")

dependencies {
  library("io.micrometer:micrometer-core:1.5.0")

  testImplementation(project(":instrumentation:micrometer:micrometer-1.5:testing"))
}
