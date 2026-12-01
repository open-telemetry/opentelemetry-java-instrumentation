import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.library-instrumentation")
}

dependencies {
  library("com.graphql-java:graphql-java:12.0")
  implementation(project(":instrumentation:graphql-java:graphql-java-common-12.0:library"))

  testImplementation(project(":instrumentation:graphql-java:graphql-java-common-12.0:testing"))

  latestDepTestLibrary("com.graphql-java:graphql-java:19.+") // see graphql-java-20.0 module
}

testing.suites {
  executions("test") {
    register("OperationNameInSpanName") {
      systemProperty("test.operationNameInSpanNameEnabled", "true")
      systemProperty("metadataConfig", "GraphQLTelemetryBuilder.setOperationNameInSpanNameEnabled(true)")
      filter {
        includeTestsMatching("*.GraphqlTest.successfulMutation")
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
      jvmArgs("-Dotel.semconv.exception.signal.preview=logs")
      systemProperty(
        "metadataConfig",
        "otel.semconv.exception.signal.preview=logs",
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
