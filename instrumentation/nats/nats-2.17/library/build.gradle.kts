plugins {
  id("otel.library-instrumentation")
  id("otel.testcontainers-testing")
}

otelJava.moduleName.set("io.opentelemetry.instrumentation.nats.v2_17")

dependencies {
  library("io.nats:jnats:2.17.2")

  compileOnly("com.google.auto.value:auto-value-annotations")
  annotationProcessor("com.google.auto.value:auto-value")

  testImplementation(project(":instrumentation:nats:nats-2.17:testing"))
}
