import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.nullaway-conventions")
}

muzzle {
  pass {
    group.set("com.graphql-java")
    module.set("graphql-java")
    versions.set("[12,20)")
    skip("230521-nf-execution")
    assertInverse.set(true)
  }
}

dependencies {
  implementation(project(":instrumentation:graphql-java:graphql-java-12.0:library"))
  implementation(project(":instrumentation:graphql-java:graphql-java-common-12.0:library"))

  library("com.graphql-java:graphql-java:12.0")

  testInstrumentation(project(":instrumentation:graphql-java:graphql-java-20.0:javaagent"))

  testImplementation(project(":instrumentation:graphql-java:graphql-java-common-12.0:testing"))

  latestDepTestLibrary("com.graphql-java:graphql-java:19.+") // see graphql-java-20.0 module
}

testing.suites {
  executions("test") {
    configureDefault {
      telemetryConfig("otel.instrumentation.graphql.operation-name-in-span-name.enabled", "true")
    }
    register("DocumentCaptureDefault") {
      systemProperty("test.graphql.default-span-name", "true")
      filter { includeTestsMatching("*.GraphqlTest.documentCapture") }
    }
    register("CaptureDocument") {
      telemetryConfig("otel.instrumentation.graphql.capture-document", "true")
      systemProperty("test.graphql.default-span-name", "true")
      systemProperty("test.graphql.capture-document", "true")
      filter { includeTestsMatching("*.GraphqlTest.documentCapture") }
    }
    register("CaptureDocumentUnsanitized") {
      telemetryConfig("otel.instrumentation.graphql.capture-document", "true")
      telemetryConfig("otel.instrumentation.graphql.query-sanitization.enabled", "false")
      systemProperty("test.graphql.default-span-name", "true")
      systemProperty("test.graphql.capture-document", "true")
      systemProperty("test.graphql.disable-sanitization", "true")
      filter { includeTestsMatching("*.GraphqlTest.documentCapture") }
    }
    register("ExceptionLogs") {
      telemetryConfig("otel.instrumentation.graphql.operation-name-in-span-name.enabled", "true")
      telemetryConfig("otel.semconv.exception.signal.preview", "logs")
      filter {
        includeTestsMatching("*.GraphqlTest.parseError")
        includeTestsMatching("*.GraphqlTest.validationError")
        includeTestsMatching("*.GraphqlTest.dataFetcherException")
        includeTestsMatching("*.GraphqlTest.dataFetcherError")
      }
    }
  }
}
