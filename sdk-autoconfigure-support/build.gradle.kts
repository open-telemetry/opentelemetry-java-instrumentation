plugins {
  id("otel.java-conventions")
  id("otel.nullaway-conventions")
  id("otel.publish-conventions")
}

otelJava.moduleName.set("io.opentelemetry.instrumentation.sdk.autoconfigure.support")

group = "io.opentelemetry.instrumentation"

dependencies {
  api("io.opentelemetry:opentelemetry-sdk-extension-autoconfigure")
  api("io.opentelemetry:opentelemetry-sdk-extension-declarative-config")

  compileOnly("com.google.code.findbugs:annotations")
  testCompileOnly("com.google.code.findbugs:annotations")
  testImplementation("io.opentelemetry.javaagent:opentelemetry-testing-common")
  testImplementation(project(":instrumentation:resources:library"))
}
