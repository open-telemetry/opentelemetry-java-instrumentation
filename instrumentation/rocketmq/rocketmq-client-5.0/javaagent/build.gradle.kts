import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig
import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.testcontainers-testing")
}

muzzle {
  pass {
    group.set("org.apache.rocketmq")
    module.set("rocketmq-client-java")
    versions.set("[5.0.0,)")
    assertInverse.set(true)
  }
}

dependencies {
  library("org.apache.rocketmq:rocketmq-client-java:5.0.0")

  testInstrumentation(project(":instrumentation:rocketmq:rocketmq-client-4.8:javaagent"))

  // earlier versions have bugs that may make tests flaky.
  testLibrary("org.apache.rocketmq:rocketmq-client-java:5.0.2")
  // rocketmq52Test covers the latest client.
  latestDepTestLibrary("org.apache.rocketmq:rocketmq-client-java:5.0.2")
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":javaagent-bootstrap"))
      implementation(project(":javaagent-extension-api"))

      val rocketmqVersion = baseVersion("5.0.0").orLatest()
      implementation("org.apache.rocketmq:rocketmq-client-java:$rocketmqVersion")
    }
  }

  unitTests("fixedVersionUnitTests") {
    dependencies {
      implementation(project(":instrumentation-api"))
      implementation(project(":instrumentation-api-incubator"))
      implementation("org.apache.rocketmq:rocketmq-client-java:5.2.2")
    }
  }

  register<JvmTestSuite>("rocketmq52Test") {
    dependencies {
      val rocketmqVersion = baseVersion("5.2.2").orLatest()
      implementation("org.apache.rocketmq:rocketmq-client-java:$rocketmqVersion")
      implementation("org.apache.rocketmq:rocketmq-tools:5.5.1")
      implementation("org.testcontainers:testcontainers")
    }
  }

  val disableWhenUnsafeDenied = Action<Test> {
    if (otelProps.denyUnsafe) {
      enabled = false
    }
  }

  executions("test") {
    configureEach(disableWhenUnsafeDenied)

    configureDefault {
      filter {
        excludeTestsMatching("RocketMqClientSuppressReceiveSpanTest")
      }
      telemetryConfig(
        "otel.instrumentation.common.messaging.experimental.receive-telemetry.enabled",
        "true",
      )
    }

    if (!otelProps.testLatestDeps) {
      // Verify that enabling experimental attributes works with a client lacking both getters.
      register("Experimental") {
        filter {
          includeTestsMatching("RocketMqClientTest.testSendAndConsumeNormalMessage")
        }
        systemProperty(
          "otel.instrumentation.common.messaging.experimental.receive-telemetry.enabled",
          "true",
        )
        systemProperty(
          "otel.instrumentation.rocketmq-client.experimental-span-attributes",
          "true",
        )
      }
    }

    register("ReceiveSpanDisabled") {
      filter {
        includeTestsMatching("RocketMqClientSuppressReceiveSpanTest")
      }
      include("**/RocketMqClientSuppressReceiveSpanTest.*")
    }

    // A SimpleConsumer pull has no process span, so it gets a receive span even when receive
    // telemetry is disabled by default.
    register("SimpleConsumerReceiveTelemetryDisabled") {
      filter {
        includeTestsMatching(
          "RocketMqSimpleConsumerTest.shouldInstrumentReceiveWhenReceiveTelemetryDisabled",
        )
      }
      include("**/RocketMqSimpleConsumerTest.*")
    }
  }

  executions("rocketmq52Test") {
    configureEach(disableWhenUnsafeDenied)

    register("Experimental") {
      telemetryConfig(
        "otel.instrumentation.rocketmq-client.experimental-span-attributes",
        "true",
      )
      telemetryConfig(
        "otel.instrumentation.common.messaging.experimental.receive-telemetry.enabled",
        "true",
      )
    }
  }
}

tasks.check {
  dependsOn(testing.suites)
}
