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
    register("DocumentCaptureDefault") {
      systemProperty("test.graphql.default-span-name", "true")
      systemProperty("metadataConfig", "GraphQLTelemetryBuilder.setDataFetcherInstrumentationEnabled(true)")
      filter { includeTestsMatching("*.GraphqlTest.documentCapture") }
    }
    register("CaptureDocument") {
      systemProperty("test.graphql.default-span-name", "true")
      systemProperty("test.graphql.capture-document", "true")
      systemProperty("metadataConfig", "GraphQLTelemetryBuilder.setDataFetcherInstrumentationEnabled(true),GraphQLTelemetryBuilder.setCaptureDocument(true)")
      filter { includeTestsMatching("*.GraphqlTest.documentCapture") }
    }
    register("CaptureDocumentUnsanitized") {
      systemProperty("test.graphql.default-span-name", "true")
      systemProperty("test.graphql.capture-document", "true")
      systemProperty("test.graphql.disable-sanitization", "true")
      systemProperty("metadataConfig", "GraphQLTelemetryBuilder.setDataFetcherInstrumentationEnabled(true),GraphQLTelemetryBuilder.setCaptureDocument(true),GraphQLTelemetryBuilder.setQuerySanitizationEnabled(false)")
      filter { includeTestsMatching("*.GraphqlTest.documentCapture") }
    }
    register("ExceptionLogs") {
      jvmArgs(
        "-Dotel.semconv.exception.signal.preview=logs",
      )
      systemProperty(
        "metadataConfig",
        "otel.instrumentation.graphql.data-fetcher.enabled=true,otel.instrumentation.graphql.operation-name-in-span-name.enabled=true,otel.semconv.exception.signal.preview=logs",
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
