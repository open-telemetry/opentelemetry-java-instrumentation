import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.nullaway-conventions")
}

muzzle {
  pass {
    group.set("org.springframework.ws")
    module.set("spring-ws-core")
    versions.set("[2.0.0.RELEASE,]")
    // broken versions, jars don't contain classes
    skip("3.0.11.RELEASE", "3.1.0")
    assertInverse.set(true)
  }
}

dependencies {
  library("org.springframework.ws:spring-ws-core:2.0.0.RELEASE")
  // Keep the baseline fixed; springBootTest covers newer Spring WS versions.
  latestDepTestLibrary("org.springframework.ws:spring-ws-core:2.0.0.RELEASE") // see test suite below

  compileOnly("com.google.auto.value:auto-value-annotations")
  annotationProcessor("com.google.auto.value:auto-value")

  testImplementation("com.sun.xml.messaging.saaj:saaj-impl:1.5.2")

  testInstrumentation(project(":instrumentation:servlet:servlet-3.0:javaagent"))
}

testing.suites {
  register<JvmTestSuite>("springBootTest") {
    dependencies {
      val springBootVersion = baseVersion("2.0.0.RELEASE").orLatest("2.+")
      implementation("org.springframework.boot:spring-boot-starter-web-services:$springBootVersion")
      implementation("org.springframework.boot:spring-boot-starter-web:$springBootVersion")

      implementation("wsdl4j:wsdl4j:1.6.3")
      implementation("com.sun.xml.messaging.saaj:saaj-impl:1.5.2")
      implementation("javax.xml.bind:jaxb-api:2.2.11")
      implementation("com.sun.xml.bind:jaxb-core:2.2.11")
      implementation("com.sun.xml.bind:jaxb-impl:2.2.11")
      implementation("javax.activation:activation:1.1.1")
      implementation(project(":instrumentation:spring:spring-ws-2.0:test-schema"))
    }
    configurations.named(sources.runtimeClasspathConfigurationName) {
      resolutionStrategy {
        // requires old logback (and therefore also old slf4j)
        force("ch.qos.logback:logback-classic:1.2.11")
        force("org.slf4j:slf4j-api:1.7.36")
      }
    }
  }

  executions("test") {
    register("Experimental") {
      systemProperty("otel.instrumentation.common.controller-telemetry.enabled", "true")
    }
  }

  executions("springBootTest") {
    configureEach {
      // required on jdk17
      jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
      jvmArgs("-XX:+IgnoreUnrecognizedVMOptions")
    }
    register("Experimental") {
      telemetryConfig("otel.instrumentation.common.controller-telemetry.enabled", "true")
    }
  }
}

tasks.check {
  dependsOn(testing.suites)
}
