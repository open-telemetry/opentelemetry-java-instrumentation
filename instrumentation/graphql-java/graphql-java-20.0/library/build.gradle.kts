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
    register("OperationNameInSpanName") {
      systemProperty("test.operationNameInSpanNameEnabled", "true")
      systemProperty(
        "metadataConfig",
        "GraphQLTelemetryBuilder.setOperationNameInSpanNameEnabled(true)",
      )
      filter {
        includeTestsMatching("*.GraphqlTest.successfulMutation")
      }
    }
    register("DataFetcher") {
      systemProperty("test.dataFetcherInstrumentationEnabled", "true")
      systemProperty("metadataConfig", "GraphQLTelemetryBuilder.setDataFetcherInstrumentationEnabled(true)")
      filter {
        includeTestsMatching("*.GraphqlTest.successfulQuery")
        includeTestsMatching("*.GraphqlTest.successfulQueryWithoutName")
        includeTestsMatching("*.GraphqlTest.dataFetcherException")
        includeTestsMatching("*.GraphqlTest.dataFetcherError")
      }
    }
    register("CaptureDocument") {
      systemProperty("test.graphql.capture-document", "true")
      systemProperty("metadataConfig", "GraphQLTelemetryBuilder.setCaptureDocument(true)")
      filter { includeTestsMatching("*.GraphqlTest.documentCapture") }
    }
    register("CaptureDocumentUnsanitized") {
      systemProperty("test.graphql.capture-document", "true")
      systemProperty("test.graphql.disable-sanitization", "true")
      systemProperty("metadataConfig", "GraphQLTelemetryBuilder.setCaptureDocument(true),GraphQLTelemetryBuilder.setQuerySanitizationEnabled(false)")
      filter { includeTestsMatching("*.GraphqlTest.documentCapture") }
    }
    register("ExceptionLogs") {
      systemProperty("test.dataFetcherInstrumentationEnabled", "true")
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
