import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig

plugins {
  id("otel.library-instrumentation")
}

base.archivesName.set("${base.archivesName.get()}-autoconfigure")

dependencies {
  implementation(project(":instrumentation:aws-sdk:aws-sdk-2.2:library"))

  library("software.amazon.awssdk:aws-core:2.2.0")
  library("software.amazon.awssdk:aws-json-protocol:2.2.0")
  // Optional service; preserve the core SDK floor and core-only runtime.
  compileOnly("software.amazon.awssdk:bedrockruntime:2.25.63")

  testImplementation(project(":instrumentation:aws-sdk:aws-sdk-2.2:testing"))

  testLibrary("software.amazon.awssdk:dynamodb:2.2.0")
  testLibrary("software.amazon.awssdk:ec2:2.2.0")
  testLibrary("software.amazon.awssdk:kinesis:2.2.0")
  testLibrary("software.amazon.awssdk:lambda:2.2.0")
  testLibrary("software.amazon.awssdk:rds:2.2.0")
  testLibrary("software.amazon.awssdk:s3:2.2.0")
  testLibrary("software.amazon.awssdk:secretsmanager:2.2.0")
  testLibrary("software.amazon.awssdk:sfn:2.2.0")
  testLibrary("software.amazon.awssdk:sns:2.2.0")
  testLibrary("software.amazon.awssdk:sqs:2.2.0")
}

testing.suites {
  register<JvmTestSuite>("testBedrockRuntime") {
    dependencies {
      implementation(project())
      implementation(project(":instrumentation:aws-sdk:aws-sdk-2.2:testing"))
      compileOnly("software.amazon.awssdk:bedrockruntime:2.26.5")
      val version = baseVersion("2.25.63").orLatest()
      runtimeOnly("software.amazon.awssdk:bedrockruntime:$version")
    }
  }

  register<JvmTestSuite>("testRdsData") {
    dependencies {
      implementation(project())
      implementation(project(":instrumentation:aws-sdk:aws-sdk-2.2:testing"))
      val version = baseVersion("2.5.54").orLatest()
      implementation("software.amazon.awssdk:rdsdata:$version")
    }
  }

  executions("test", "testRdsData") {
    configureEach {
      systemProperty("otel.instrumentation.aws-sdk.experimental-span-attributes", true)
      systemProperty("otel.instrumentation.aws-sdk.experimental-record-individual-http-error", true)
      systemProperty("otel.instrumentation.common.messaging.headers.included", "Test-Message-*")
      systemProperty("otel.instrumentation.common.messaging.headers.excluded", "*-Excluded-Header")
      systemProperty("testLatestDeps", otelProps.testLatestDeps)
    }
  }

  executions("testBedrockRuntime") {
    configureEach {
      filter.includeTestsMatching("Aws2BedrockRuntimeTest.testConverseStream")
    }
    register("CaptureMessageContent") {
      telemetryConfig("otel.instrumentation.genai.capture-message-content", "true")
    }
  }
}

tasks {
  check {
    dependsOn(testing.suites)
  }
}
