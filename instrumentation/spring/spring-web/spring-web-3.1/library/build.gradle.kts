plugins {
  id("otel.library-instrumentation")
  id("otel.nullaway-conventions")
}

otelJava.moduleName.set("io.opentelemetry.instrumentation.spring.web.v3_1")

dependencies {
  library("org.springframework:spring-web:3.1.0.RELEASE")

  testImplementation("io.opentelemetry:opentelemetry-sdk-testing")
}

// spring 6 requires java 17
if (otelProps.testLatestDeps) {
  otelJava {
    minJavaVersionSupported.set(JavaVersion.VERSION_17)
  }
}
