plugins {
  id("otel.library-instrumentation")
}

otelJava.moduleName.set("io.opentelemetry.instrumentation.failsafe.v3_0")

dependencies {
  library("dev.failsafe:failsafe:3.0.1")
}
