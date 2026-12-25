plugins {
  id("otel.library-instrumentation")
}

otelJava.moduleName.set("io.opentelemetry.instrumentation.servlet.common.javax")

dependencies {
  implementation(project(":instrumentation:servlet:servlet-common:library"))

  compileOnly("javax.servlet:servlet-api:2.3")
}
