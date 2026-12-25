import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.library-instrumentation")
}

otelJava.moduleName.set("io.opentelemetry.instrumentation.graphql.common.v12_0")

dependencies {
  library("com.graphql-java:graphql-java:12.0")
}

if (otelProps.testLatestDeps) {
  otelJava {
    minJavaVersionSupported.set(JavaVersion.VERSION_11)
  }
}

testing.executions {
  suite("test") {
    execution("ExceptionSignalLogs") {
      jvmArgs("-Dotel.semconv.exception.signal.preview=logs")
    }
    execution("ExceptionSignalLogsDup") {
      jvmArgs("-Dotel.semconv.exception.signal.preview=logs/dup")
    }
  }
}
