plugins {
  id("otel.library-instrumentation")
}

otelJava.moduleName.set("io.opentelemetry.instrumentation.kafkaclients.common.v0_11")

dependencies {
  compileOnly(project(":muzzle"))
  compileOnly("org.apache.kafka:kafka-clients:0.11.0.0")
  compileOnly("com.google.auto.value:auto-value-annotations")
  annotationProcessor("com.google.auto.value:auto-value")

  testImplementation("org.apache.kafka:kafka-clients:0.11.0.0")
}
