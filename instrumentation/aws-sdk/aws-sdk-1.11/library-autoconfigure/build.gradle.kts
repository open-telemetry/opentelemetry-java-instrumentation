import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig

plugins {
  id("otel.library-instrumentation")
}

otelJava.moduleName.set("io.opentelemetry.instrumentation.awssdk.v1_11.autoconfigure")

base.archivesName.set("${base.archivesName.get()}-autoconfigure")

dependencies {
  implementation(project(":instrumentation:aws-sdk:aws-sdk-1.11:library"))

  library("com.amazonaws:aws-java-sdk-core:1.11.0")

  testImplementation(project(":instrumentation:aws-sdk:aws-sdk-1.11:testing"))

  testLibrary("com.amazonaws:aws-java-sdk-s3:1.11.106")
  testLibrary("com.amazonaws:aws-java-sdk-rds:1.11.106")
  testLibrary("com.amazonaws:aws-java-sdk-ec2:1.11.106")
  testLibrary("com.amazonaws:aws-java-sdk-kinesis:1.11.106")
  testLibrary("com.amazonaws:aws-java-sdk-dynamodb:1.11.106")
  testLibrary("com.amazonaws:aws-java-sdk-sns:1.11.106")
  testLibrary("com.amazonaws:aws-java-sdk-sqs:1.11.106")
}

testing.executions {
  suite("test") {
    allExecutions {
      systemProperty("otel.instrumentation.common.messaging.headers.included", "Test-Message-Header")
    }
    defaultExecution {
      filter.excludeTestsMatching("SqsSuppressReceiveSpansTest")
    }
    execution("ExperimentalAttributes") {
      telemetryConfig("otel.instrumentation.aws-sdk.experimental-span-attributes", "true")
      filter.excludeTestsMatching("SqsSuppressReceiveSpansTest")
    }
    execution("ReceiveTelemetry") {
      telemetryConfig("otel.instrumentation.aws-sdk.experimental-span-attributes", "true")
      telemetryConfig("otel.instrumentation.common.messaging.experimental.receive-telemetry.enabled", "true")
      filter.includeTestsMatching("SqsTracingTest")
    }
    execution("ReceiveSpansDisabled") {
      filter {
        includeTestsMatching("SqsSuppressReceiveSpansTest")
      }
      include("**/SqsSuppressReceiveSpansTest.*")
    }
  }
}

if (!otelProps.testLatestDeps) {
  configurations.testRuntimeClasspath {
    resolutionStrategy {
      eachDependency {
        // early versions of aws sdk are not compatible with jackson 2.16.0
        if (requested.group.startsWith("com.fasterxml.jackson")) {
          useVersion("2.15.3")
        }
      }
    }
  }
}
