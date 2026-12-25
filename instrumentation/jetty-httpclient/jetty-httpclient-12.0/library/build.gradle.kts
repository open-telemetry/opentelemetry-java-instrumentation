plugins {
  id("otel.library-instrumentation")
}

otelJava.moduleName.set("io.opentelemetry.instrumentation.jetty.httpclient.v12_0")

otelJava {
  minJavaVersionSupported.set(JavaVersion.VERSION_17)
}

dependencies {
  library("org.eclipse.jetty:jetty-client:12.0.0")

  testImplementation(project(":instrumentation:jetty-httpclient:jetty-httpclient-12.0:testing"))
}
