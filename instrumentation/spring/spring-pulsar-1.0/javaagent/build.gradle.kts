import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig
import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.nullaway-conventions")
  id("otel.testcontainers-testing")
}

muzzle {
  pass {
    group.set("org.springframework.pulsar")
    module.set("spring-pulsar")
    versions.set("[1.0.0,)")
    assertInverse.set(true)
    excludeInstrumentationName("pulsar-2.8")
  }
}

dependencies {
  library("org.springframework.pulsar:spring-pulsar:1.0.0")
  implementation(project(":instrumentation:pulsar:pulsar-2.8:javaagent"))

  testInstrumentation(project(":instrumentation:pulsar:pulsar-2.8:javaagent"))

  testImplementation(project(":instrumentation:spring:spring-pulsar-1.0:testing"))

  testLibrary("org.springframework.boot:spring-boot-starter-test:3.2.4")
  testLibrary("org.springframework.boot:spring-boot-starter:3.2.4")

  if (otelProps.testLatestDeps) {
    testLibrary("org.springframework.boot:spring-boot-starter-pulsar:latest.release")
  }
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":instrumentation:pulsar:pulsar-2.8:javaagent"))
      implementation(project(":javaagent-bootstrap"))
      implementation(project(":javaagent-extension-api"))
      implementation("org.apache.pulsar:pulsar-client:2.8.0")
    }
  }

  register<JvmTestSuite>("testReceiveSpansDisabled") {
    dependencies {
      implementation(project(":instrumentation:spring:spring-pulsar-1.0:testing"))

      val springBootVersion = baseVersion("3.2.4").orLatest()
      val springPulsarVersion = baseVersion("1.0.0").orLatest()
      implementation("org.springframework.boot:spring-boot-starter-test:$springBootVersion")
      implementation("org.springframework.boot:spring-boot-starter:$springBootVersion")
      if (otelProps.testLatestDeps) {
        implementation("org.springframework.boot:spring-boot-starter-pulsar:$springPulsarVersion")
      } else {
        implementation("org.springframework.pulsar:spring-pulsar:$springPulsarVersion")
      }
    }
  }
}

testing.executions {
  suite("testReceiveSpansDisabled") {
    allExecutions {
      if (otelProps.denyUnsafe) {
        enabled = false
      }
      jvmArgs("-Dotel.instrumentation.common.messaging.experimental.receive-telemetry.enabled=false")
      telemetryConfig("otel.instrumentation.pulsar.experimental-span-attributes", "true")
    }
  }

  suite("test") {
    allExecutions {
      if (otelProps.denyUnsafe) {
        enabled = false
      }
    }
    defaultExecution {
      jvmArgs("-Dotel.instrumentation.pulsar.experimental-span-attributes=false")
      telemetryConfig(
        "otel.instrumentation.common.messaging.experimental.receive-telemetry.enabled",
        "true",
      )
    }
  }
}

tasks {
  check {
    dependsOn(
      testing.suites,
    )
  }
}

// spring 6 requires java 17
otelJava {
  minJavaVersionSupported.set(JavaVersion.VERSION_17)
}
