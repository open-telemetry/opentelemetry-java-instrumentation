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
    register("DocumentCaptureDefault") {
      systemProperty("test.graphql.default-span-name", "true")
      filter { includeTestsMatching("*.GraphqlTest.documentCapture") }
    }
    register("CaptureDocument") {
      systemProperty("test.graphql.default-span-name", "true")
      systemProperty("test.graphql.capture-document", "true")
      systemProperty("metadataConfig", "GraphQLTelemetryBuilder.setCaptureDocument(true)")
      filter { includeTestsMatching("*.GraphqlTest.documentCapture") }
    }
    register("CaptureDocumentUnsanitized") {
      systemProperty("test.graphql.default-span-name", "true")
      systemProperty("test.graphql.capture-document", "true")
      systemProperty("test.graphql.disable-sanitization", "true")
      systemProperty("metadataConfig", "GraphQLTelemetryBuilder.setCaptureDocument(true),GraphQLTelemetryBuilder.setQuerySanitizationEnabled(false)")
      filter { includeTestsMatching("*.GraphqlTest.documentCapture") }
    }
    register("ExceptionLogs") {
      jvmArgs("-Dotel.semconv.exception.signal.preview=logs")
      systemProperty(
        "metadataConfig",
        "otel.instrumentation.graphql.operation-name-in-span-name.enabled=true,otel.semconv.exception.signal.preview=logs",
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
