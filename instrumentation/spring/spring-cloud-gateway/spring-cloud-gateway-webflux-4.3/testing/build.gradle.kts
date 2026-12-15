import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig

plugins {
  id("otel.javaagent-testing")
}

dependencies {
  testInstrumentation(project(":instrumentation:spring:spring-cloud-gateway:spring-cloud-gateway-2.0:javaagent"))

  testInstrumentation(project(":instrumentation:netty:netty-4.1:javaagent"))
  testInstrumentation(project(":instrumentation:reactor:reactor-3.1:javaagent"))
  testInstrumentation(project(":instrumentation:reactor:reactor-netty:reactor-netty-1.0:javaagent"))
  testInstrumentation(project(":instrumentation:spring:spring-webflux:spring-webflux-5.0:javaagent"))

  testImplementation(project(":instrumentation:spring:spring-cloud-gateway:spring-cloud-gateway-common:testing"))

  // classes in test setup require 5.0+
  testLibrary("org.springframework.cloud:spring-cloud-starter-gateway-server-webflux:5.0.0")
  testLibrary("org.springframework.boot:spring-boot-starter-test:4.0.0")

  // latest Spring Cloud release is not compatible with Spring Boot 4.1
  latestDepTestLibrary("org.springframework.boot:spring-boot-starter-test:4.0.+") // related dependency
}

testing.suites {
  executions("test") {
    configureEach {
      jvmArgs("-Dotel.instrumentation.common.controller-telemetry.enabled=true")
    }
    register("ExperimentalAttributes") {
      telemetryConfig("otel.instrumentation.spring-cloud-gateway.experimental-span-attributes", "true")
    }
  }
}

// spring 7 requires java 17
otelJava {
  minJavaVersionSupported.set(JavaVersion.VERSION_17)
}
