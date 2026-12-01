import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.library-instrumentation")
}

dependencies {
  library("com.graphql-java:graphql-java:20.0")
  implementation(project(":instrumentation:graphql-java:graphql-java-common-12.0:library"))

  testImplementation(project(":instrumentation:graphql-java:graphql-java-common-12.0:testing"))
}

if (otelProps.testLatestDeps) {
  otelJava {
    minJavaVersionSupported.set(JavaVersion.VERSION_11)
  }
}

testing.suites {
  executions("test") {
    configureEach {
      jvmArgs("-Dotel.instrumentation.graphql.data-fetcher.enabled=true")
    }
    register("OperationNameInSpanName") {
      systemProperty("test.operationNameInSpanNameEnabled", "true")
      systemProperty(
        "metadataConfig",
        "GraphQLTelemetryBuilder.setDataFetcherInstrumentationEnabled(true),GraphQLTelemetryBuilder.setOperationNameInSpanNameEnabled(true)",
      )
      filter {
        includeTestsMatching("*.GraphqlTest.successfulMutation")
      }
    }
    register("ExceptionLogs") {
      jvmArgs(
        "-Dotel.semconv.exception.signal.preview=logs",
      )
      systemProperty(
        "metadataConfig",
        "GraphQLTelemetryBuilder.setDataFetcherInstrumentationEnabled(true),otel.semconv.exception.signal.preview=logs",
      )
      filter {
        includeTestsMatching("*.GraphqlTest.parseError")
        includeTestsMatching("*.GraphqlTest.validationError")
        includeTestsMatching("*.GraphqlTest.dataFetcherException")
        includeTestsMatching("*.GraphqlTest.dataFetcherError")
      }
    }
  }
}
