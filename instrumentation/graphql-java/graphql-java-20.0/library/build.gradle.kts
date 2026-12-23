import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.library-instrumentation")
}

otelJava.moduleName.set("io.opentelemetry.instrumentation.graphql.v20_0")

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

testing.executions {
  suite("test") {
    execution("OperationNameInSpanName") {
      systemProperty("test.operationNameInSpanNameEnabled", "true")
      systemProperty(
        "metadataConfig",
        "GraphQLTelemetryBuilder.setOperationNameInSpanNameEnabled(true)",
      )
      filter {
        includeTestsMatching("*.GraphqlTest.successfulMutation")
      }
    }
    execution("DataFetcher") {
      systemProperty("test.dataFetcherInstrumentationEnabled", "true")
      systemProperty("metadataConfig", "GraphQLTelemetryBuilder.setDataFetcherInstrumentationEnabled(true)")
      filter {
        includeTestsMatching("*.GraphqlTest.successfulQuery")
        includeTestsMatching("*.GraphqlTest.successfulQueryWithoutName")
        includeTestsMatching("*.GraphqlTest.dataFetcherException")
        includeTestsMatching("*.GraphqlTest.dataFetcherError")
      }
    }
    execution("CaptureDocument") {
      systemProperty("test.graphql.capture-document", "true")
      systemProperty("metadataConfig", "GraphQLTelemetryBuilder.setCaptureDocument(true)")
      filter {
        includeTestsMatching("*.GraphqlTest.successfulQuery")
        includeTestsMatching("*.GraphqlTest.successfulQueryWithoutName")
        includeTestsMatching("*.GraphqlTest.successfulMutation")
        includeTestsMatching("*.GraphqlTest.dataFetcherError")
      }
    }
    execution("ExceptionLogs") {
      jvmArgs(
        "-Dotel.semconv.exception.signal.preview=logs",
      )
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
