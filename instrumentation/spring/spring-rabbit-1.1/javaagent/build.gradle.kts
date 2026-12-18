import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.nullaway-conventions")
  id("otel.testcontainers-testing")
}

muzzle {
  pass {
    group.set("org.springframework.amqp")
    module.set("spring-rabbit")
    versions.set("[1.1.0.RELEASE,)")
    assertInverse.set(true)
  }
}

dependencies {
  library("org.springframework.amqp:spring-rabbit:1.1.0.RELEASE")
  // version21Test covers the latest Spring Rabbit runtime.
  latestDepTestLibrary("org.springframework.amqp:spring-rabbit:1.1.0.RELEASE") // see test suite below

  testInstrumentation(project(":instrumentation:rabbitmq-2.7:javaagent"))
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":javaagent-extension-api"))
      implementation("org.springframework.amqp:spring-rabbit:${baseVersion("2.1.7.RELEASE").orLatest()}")
    }
  }

  register<JvmTestSuite>("version20Test") {
    dependencies {
      implementation("io.opentelemetry:opentelemetry-sdk-testing")
      implementation("org.testcontainers:testcontainers")
      implementation("org.springframework.amqp:spring-rabbit:2.0.1.RELEASE")
    }
  }

  register<JvmTestSuite>("version21Test") {
    dependencies {
      implementation("io.opentelemetry:opentelemetry-sdk-testing")
      implementation("org.testcontainers:testcontainers")
      implementation("org.springframework.amqp:spring-rabbit:${baseVersion("2.1.7.RELEASE").orLatest()}")
      implementation("org.springframework.boot:spring-boot-starter-test:${baseVersion("1.5.22.RELEASE").orLatest()}")
      implementation("org.springframework.boot:spring-boot-starter:${baseVersion("1.5.22.RELEASE").orLatest()}")

      if (otelProps.testLatestDeps) {
        implementation("org.springframework.boot:spring-boot-starter-rabbitmq:latest.release")
        // spring-retry is required by org.springframework.amqp:spring-rabbit:4.0.0
        implementation("org.springframework.retry:spring-retry:latest.release")
      }
    }

    if (!otelProps.testLatestDeps) {
      configurations.named(sources.runtimeClasspathConfigurationName) {
        resolutionStrategy {
          // Spring Boot 1.5 requires Logback with SLF4J 1.7.
          force("ch.qos.logback:logback-classic:1.2.11")
          force("org.slf4j:slf4j-api:1.7.36")
        }
      }
    }
  }

  executions("version21Test") {
    configureEach {
      systemProperty("testLatestDeps", otelProps.testLatestDeps)
    }

    register("SpringDisabled") {
      filter {
        includeTestsMatching("*SpringRabbitRegistrationTest")
        includeTestsMatching("*SpringRabbitTemplateTest")
      }
      systemProperty("otel.instrumentation.spring-rabbit.enabled", "false")
    }
  }
}

tasks {
  withType<Test>().configureEach {
    // add byte buddy agent for mockito
    classpath.find { it.name.contains("byte-buddy-agent") }?.apply {
      jvmArgs("-javaagent:$absolutePath")
    }
  }

  check {
    dependsOn(testing.suites)
  }
}

// spring 6 requires java 17
if (otelProps.testLatestDeps) {
  otelJava {
    minJavaVersionSupported.set(JavaVersion.VERSION_17)
  }
}
