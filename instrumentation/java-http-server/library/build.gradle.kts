plugins {
  id("otel.library-instrumentation")
  id("otel.nullaway-conventions")
}

otelJava.moduleName.set("io.opentelemetry.instrumentation.javahttpserver")

dependencies {
  testImplementation(project(":instrumentation:java-http-server:testing"))
}
