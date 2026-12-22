plugins {
  id("otel.java-conventions")
  id("otel.publish-conventions")
  id("otel.nullaway-conventions")
}

otelJava.moduleName.set("io.opentelemetry.instrumentation.declarativeconfig.bridge")

group = "io.opentelemetry.instrumentation"

dependencies {
  implementation("io.opentelemetry:opentelemetry-sdk-extension-autoconfigure-spi")
  implementation("io.opentelemetry:opentelemetry-api-incubator")

  testImplementation("io.opentelemetry:opentelemetry-sdk-extension-declarative-config")

  compileOnly("com.google.code.findbugs:annotations")
  testCompileOnly("com.google.code.findbugs:annotations")
}
