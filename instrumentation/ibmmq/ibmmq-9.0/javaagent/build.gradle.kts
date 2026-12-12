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
    module.set("com.ibm.mq.allclient")
    versions.set("[9.0.4.0,)")
    // No assertInverse: 9.0.4.0 is com.ibm.mq.allclient's first-ever published version (confirmed
    // against Maven Central), so there is no earlier real version for the generated "should fail
    // below the floor" check to run against -- it resolves to an empty classpath, and this
    // module's classLoaderOptimization() correctly declines to engage with an empty classpath,
    // which muzzle then reports as an unexpected pass rather than recognizing there was nothing to
    // test.
  }
}

dependencies {
  implementation(project(":instrumentation:ibmmq:ibmmq-common:javaagent"))

  library("com.ibm.mq:com.ibm.mq.allclient:9.3.5.0")

  // The allclient artifact does not bundle the JMS API; needed for the
  // javax.jms.MessageListener/Message class literals used by the async listener and receive paths.
  compileOnly("javax.jms:jms-api:1.1-rev-1")

  // compileOnly above does not reach the test classpath. JMS 2.0 is used for tests because
  // Connection/Session only became AutoCloseable in 2.0 (try-with-resources will not compile against
  // jms-api 1.1). Main source still targets 1.1.
  testImplementation("javax.jms:javax.jms-api:2.0.1")

  // This module only enriches spans that the generic JMS instrumentation creates, so that module
  // must be present in the test agent for there to be anything to enrich.
  testInstrumentation(project(":instrumentation:jms:jms-1.1:javaagent"))
  testInstrumentation(project(":instrumentation:ibmmq:ibmmq-9.3:javaagent"))
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":instrumentation:ibmmq:ibmmq-common:javaagent"))
      implementation(project(":instrumentation-api"))
      implementation(project(":instrumentation-api-incubator"))
      implementation("com.ibm.mq:com.ibm.mq.allclient:9.3.5.0")
      implementation("javax.jms:javax.jms-api:2.0.1")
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
