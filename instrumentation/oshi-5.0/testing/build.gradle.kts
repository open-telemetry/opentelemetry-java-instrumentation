plugins {
  id("otel.java-conventions")
  id("otel.nullaway-conventions")
}

dependencies {
  api("io.opentelemetry.javaagent:opentelemetry-testing-common")
}
