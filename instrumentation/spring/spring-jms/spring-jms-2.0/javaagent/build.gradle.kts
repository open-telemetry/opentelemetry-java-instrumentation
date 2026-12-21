import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig
import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.nullaway-conventions")
}

muzzle {
  pass {
    group.set("org.springframework")
    module.set("spring-jms")
    versions.set("[2.0,6)")
    extraDependency("javax.jms:jms-api:1.1-rev-1")
    excludeInstrumentationName("jms")
    assertInverse.set(true)
  }
}

dependencies {
  bootstrap(project(":instrumentation:jms:jms-common-1.1:bootstrap"))
  implementation(project(":instrumentation:jms:jms-common-1.1:javaagent"))
  implementation(project(":instrumentation:jms:jms-1.1:javaagent"))
  compileOnly("org.springframework:spring-jms:2.0")
  compileOnly("javax.jms:jms-api:1.1-rev-1")

  compileOnly("com.google.auto.value:auto-value-annotations")
  annotationProcessor("com.google.auto.value:auto-value")

  testInstrumentation(project(":instrumentation:jms:jms-1.1:javaagent"))
  testInstrumentation(project(":instrumentation:spring:spring-jms:spring-jms-6.0:javaagent"))
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":javaagent-bootstrap"))
      implementation(project(":instrumentation:jms:jms-common-1.1:bootstrap"))
      implementation(project(":instrumentation:jms:jms-1.1:javaagent"))
      implementation(project(":instrumentation:jms:jms-common-1.1:javaagent"))
      implementation(project(":javaagent-extension-api"))
      implementation("javax.jms:jms-api:1.1-rev-1")
    }
  }

  named<JvmTestSuite>("test") {
    dependencies {
      implementation(project(":instrumentation:spring:spring-jms:spring-jms-2.0:testing"))
      implementation("org.springframework:spring-jms:2.0")
      implementation("javax.jms:jms-api:1.1-rev-1")
      implementation("org.hornetq:hornetq-jms-client:2.4.7.Final")
      implementation("org.hornetq:hornetq-jms-server:2.4.7.Final") {
        // this doesn't exist in maven central, and doesn't seem to be needed anyways
        exclude("org.jboss.naming", "jnpserver")
      }
    }
  }

  register<JvmTestSuite>("version30Test") {
    sources {
      java {
        setSrcDirs(listOf("src/test/java"))
      }
    }
    dependencies {
      implementation(project(":instrumentation:spring:spring-jms:spring-jms-2.0:testing"))
      implementation("org.springframework:spring-jms:3.0.0.RELEASE")
      implementation("org.springframework:spring-tx:3.0.0.RELEASE")
      implementation("javax.jms:jms-api:1.1-rev-1")
      implementation("org.hornetq:hornetq-jms-client:2.4.7.Final")
      implementation("org.hornetq:hornetq-jms-server:2.4.7.Final") {
        // this doesn't exist in maven central, and doesn't seem to be needed anyways
        exclude("org.jboss.naming", "jnpserver")
      }
    }
  }

  register<JvmTestSuite>("springBootTest") {
    dependencies {
      compileOnly("org.jetbrains:annotations:17.0.0")
      implementation(project(":instrumentation:spring:spring-jms:spring-jms-2.0:testing"))
      implementation("org.springframework:spring-jms:${baseVersion("5.3.9").orLatest("5.+")}")
      implementation("org.springframework.boot:spring-boot-starter-activemq:2.5.3")
      implementation("org.springframework.boot:spring-boot-starter-test:2.5.3") {
        exclude("org.junit.vintage", "junit-vintage-engine")
      }
      implementation("org.hornetq:hornetq-jms-client:2.4.7.Final")
      implementation("org.hornetq:hornetq-jms-server:2.4.7.Final") {
        exclude("org.jboss.naming", "jnpserver")
      }
    }
  }

  register<JvmTestSuite>("testReceiveSpansDisabled") {
    dependencies {
      implementation(project(":instrumentation:spring:spring-jms:spring-jms-2.0:testing"))
      // this is just to avoid a bit more copy-pasting
      implementation(sourceSets["springBootTest"].output)
    }

    project.configurations.named(sources.implementationConfigurationName) {
      extendsFrom(configurations["springBootTestImplementation"])
    }
  }
}

testing.executions {
  suite("springBootTest") {
    // this does not apply to testReceiveSpansDisabled
    defaultExecution {
      telemetryConfig("otel.instrumentation.common.messaging.experimental.receive-telemetry.enabled", "true")
    }

    execution("JmsDisabled") {
      filter {
        includeTestsMatching(
          "*.receivingMessageInSpringListenerGeneratesSpansWithJmsDisabled",
        )
      }
      systemProperty("otel.instrumentation.jms.enabled", "false")
      // receive telemetry is enabled here because the jms instrumentation that would create the
      // receive operation is disabled, so the process operation owns the messaging telemetry
      systemProperty("otel.instrumentation.common.messaging.experimental.receive-telemetry.enabled", "true")

      systemProperty("testJmsDisabled", "true")
    }
  }

  suite("test") {
    execution("ReceiveTelemetryEnabled") {
      jvmArgs("-Dotel.instrumentation.common.messaging.experimental.receive-telemetry.enabled=true")
    }
  }
}

tasks {
  check {
    dependsOn(testing.suites)
  }
}
