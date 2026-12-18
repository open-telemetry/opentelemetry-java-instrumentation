plugins {
  id("otel.java-conventions")
  id("otel.nullaway-conventions")
  id("otel.publish-conventions")
}

otelJava.moduleName.set("io.opentelemetry.javaagent.extension")

group = "io.opentelemetry.javaagent"

dependencies {
  api("io.opentelemetry:opentelemetry-sdk")
  api("io.opentelemetry:opentelemetry-sdk-extension-autoconfigure-spi")
  api("net.bytebuddy:byte-buddy-dep")
  compileOnly("com.fasterxml.jackson.core:jackson-annotations")

  implementation(project(":instrumentation-api"))
  implementation(project(":instrumentation-api-incubator"))

  // autoconfigure is unstable, do not expose as api
  implementation("io.opentelemetry:opentelemetry-sdk-extension-autoconfigure")

  testImplementation("io.opentelemetry:opentelemetry-sdk-extension-incubator")
  testImplementation(project(":declarative-config-bridge"))

  // Used by byte-buddy but not brought in as a transitive dependency.
  compileOnly("com.google.code.findbugs:annotations")
}

// Needed by mockito
configurations.testRuntimeClasspath {
  exclude("net.bytebuddy", "byte-buddy-dep")
}
