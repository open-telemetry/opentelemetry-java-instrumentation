import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig
import io.opentelemetry.instrumentation.gradle.unitTests
import java.time.Duration

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.nullaway-conventions")
  id("otel.testcontainers-testing")
}

muzzle {
  pass {
    group.set("com.ibm.mq")
    module.set("com.ibm.mq.jakarta.client")
    versions.set("[9.3.0.0,)")
    assertInverse.set(true)
  }
}

dependencies {
  implementation(project(":instrumentation:ibmmq:ibmmq-common:javaagent"))

  library("com.ibm.mq:com.ibm.mq.jakarta.client:9.3.5.0")

  // com.ibm.mq.jakarta.client does not bundle the JMS API; needed for the
  // jakarta.jms.MessageListener/Message class literals used by the async listener and receive
  // paths.
  compileOnly("jakarta.jms:jakarta.jms-api:3.0.0")

  testImplementation("jakarta.jms:jakarta.jms-api:3.0.0")

  // This module only enriches spans that the generic JMS instrumentation creates, so that module
  // must be present in the test agent for there to be anything to enrich.
  testInstrumentation(project(":instrumentation:jms:jms-3.0:javaagent"))
  testInstrumentation(project(":instrumentation:ibmmq:ibmmq-9.0:javaagent"))
}

// The generic jakarta JMS instrumentation that this module enriches requires Java 11.
otelJava {
  minJavaVersionSupported.set(JavaVersion.VERSION_11)
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":instrumentation:ibmmq:ibmmq-common:javaagent"))
      implementation(project(":instrumentation-api"))
      implementation(project(":instrumentation-api-incubator"))
      implementation("com.ibm.mq:com.ibm.mq.jakarta.client:9.3.5.0")
      implementation("jakarta.jms:jakarta.jms-api:3.0.0")
    }
  }

  executions("test") {
    configureEach {
      // Above the repository wide 15 minute default: these tests start a real queue manager from a
      // large image on icr.io, and a cold runner has spent longer than that pulling and booting it
      // before the first test runs. The tests themselves take seconds.
      timeout.set(Duration.ofMinutes(30))
    }

    configureDefault {
      telemetryConfig("otel.instrumentation.common.messaging.experimental.receive-telemetry.enabled", "true")
    }

    // The queue manager identifier is an opt-in attribute, so the default test task asserts it is
    // absent and this variant asserts it is emitted once enabled.
    register("Experimental") {
      telemetryConfig("otel.instrumentation.common.messaging.experimental.receive-telemetry.enabled", "true")
      telemetryConfig("otel.instrumentation.ibmmq.experimental-span-attributes", "true")
    }
  }
}
