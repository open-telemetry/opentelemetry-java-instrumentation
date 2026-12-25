plugins {
  id("otel.library-instrumentation")
}

otelJava.moduleName.set("io.opentelemetry.instrumentation.helidon.v4_3")

otelJava {
  minJavaVersionSupported.set(JavaVersion.VERSION_21)
}

if (otelProps.testLatestDeps) {
  java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(27))
  }
}

dependencies {
  library("io.helidon.webserver:helidon-webserver:4.3.0")
  testImplementation(project(":instrumentation:helidon-4.3:testing"))
}
