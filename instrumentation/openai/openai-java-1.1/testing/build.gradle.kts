plugins {
  id("otel.java-conventions")
}

dependencies {
  api("io.opentelemetry.javaagent:opentelemetry-testing-common")
  api("com.openai:openai-java:1.1.0")
  api(project(":instrumentation:openai:openai-java-1.1:test-openai3-helper"))
}
