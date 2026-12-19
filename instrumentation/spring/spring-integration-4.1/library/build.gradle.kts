plugins {
  id("otel.library-instrumentation")
  id("otel.nullaway-conventions")
  id("otel.testcontainers-testing")
}

otelJava.moduleName.set("io.opentelemetry.instrumentation.spring.integration.v4_1")

dependencies {
  compileOnly("com.google.auto.value:auto-value-annotations")
  annotationProcessor("com.google.auto.value:auto-value")

  library("org.springframework.integration:spring-integration-core:4.1.0.RELEASE")

  latestDepTestLibrary("org.springframework.integration:spring-integration-core:4.1.0.RELEASE") // see test suite below
}

testing.suites {
  named<JvmTestSuite>("test") {
    dependencies {
      implementation(project(":instrumentation:spring:spring-integration-4.1:testing"))
    }
  }

  register<JvmTestSuite>("springCloudStreamTest") {
    dependencies {
      implementation(project())
      implementation(project(":instrumentation:spring:spring-integration-4.1:testing"))
      implementation("org.springframework.integration:spring-integration-core:${baseVersion("4.1.0.RELEASE").orLatest("5.+")}")
      implementation("org.springframework.boot:spring-boot-starter-test:${baseVersion("1.5.22.RELEASE").orLatest("2.+")}")
      implementation("org.springframework.boot:spring-boot-starter:${baseVersion("1.5.22.RELEASE").orLatest("2.+")}")
      implementation("org.springframework.cloud:spring-cloud-stream:${baseVersion("2.2.1.RELEASE").orLatest("3.+")}")
      implementation("org.springframework.cloud:spring-cloud-stream-binder-rabbit:${baseVersion("2.2.1.RELEASE").orLatest("3.+")}")
    }
  }
}

tasks {
  check {
    dependsOn(testing.suites)
  }
}

configurations.named("springCloudStreamTestRuntimeClasspath") {
  resolutionStrategy {
    // requires old logback (and therefore also old slf4j)
    force("ch.qos.logback:logback-classic:1.2.11")
    force("org.slf4j:slf4j-api:1.7.36")
  }
}
