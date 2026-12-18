plugins {
  id("otel.library-instrumentation")
  id("otel.nullaway-conventions")
}

otelJava.moduleName.set("io.opentelemetry.instrumentation.iceberg.v1_8")

dependencies {
  library("org.apache.iceberg:iceberg-core:1.8.1")
  testImplementation(project(":instrumentation:iceberg-1.8:testing"))
  implementation("io.opentelemetry:opentelemetry-api-incubator")
}

otelJava {
  minJavaVersionSupported.set(JavaVersion.VERSION_11)
}
