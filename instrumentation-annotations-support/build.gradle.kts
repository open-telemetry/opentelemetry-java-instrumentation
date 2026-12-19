plugins {
  id("otel.java-conventions")
  id("otel.nullaway-conventions")
  id("otel.jacoco-conventions")
  id("otel.osgi-conventions")
  id("otel.publish-conventions")
}

otelJava.moduleName.set("io.opentelemetry.instrumentation.api.annotation.support")

group = "io.opentelemetry.instrumentation"

dependencies {
  implementation(project(":instrumentation-api"))

  api("io.opentelemetry:opentelemetry-api")
  api("io.opentelemetry.semconv:opentelemetry-semconv")

  compileOnly("com.google.auto.value:auto-value-annotations")
  annotationProcessor("com.google.auto.value:auto-value")

  testImplementation("io.opentelemetry.javaagent:opentelemetry-testing-common")
  testImplementation("io.opentelemetry:opentelemetry-sdk-testing")
}
