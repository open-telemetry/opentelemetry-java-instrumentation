import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.nullaway-conventions")
}

muzzle {
  pass {
    group.set("org.springframework.boot")
    module.set("spring-boot-actuator-autoconfigure")
    versions.set("[2.0.0.RELEASE,)")
    assertInverse.set(true)
    extraDependency("io.micrometer:micrometer-core:1.5.0")
  }
}

dependencies {
  library("org.springframework.boot:spring-boot-actuator-autoconfigure:2.0.0.RELEASE")
  library("io.micrometer:micrometer-core:1.5.0")
  testLibrary("io.micrometer:micrometer-registry-prometheus:1.0.1")

  if (otelProps.testLatestDeps) {
    // Micrometer moved into its own Spring Boot starter in version 4
    testLibrary("org.springframework.boot:spring-boot-starter-micrometer-metrics:4.0.0")
  }

  implementation(project(":instrumentation:micrometer:micrometer-1.5:javaagent"))

  // dependency management pins logback-classic to 1.3 which is the last release that supports java 8
  latestDepTestLibrary("ch.qos.logback:logback-classic:latest.release")
}

testing.suites {
  register<JvmTestSuite>("springBoot35Test") {
    dependencies {
      implementation("org.springframework.boot:spring-boot-actuator-autoconfigure:3.5.16")
      implementation("io.micrometer:micrometer-core:1.15.12")
      runtimeOnly("ch.qos.logback:logback-classic:1.5.34")
    }
    sources.java.srcDir("src/test/java")
  }

  register<JvmTestSuite>("springBoot4Test") {
    dependencies {
      implementation("org.springframework.boot:spring-boot-starter-micrometer-metrics:${baseVersion("4.0.0").orLatest()}")
    }
    sources.java.srcDir("src/test/java")
  }

  executions("springBoot35Test", "springBoot4Test") {
    configureEach {
      isEnabled =
        isEnabled && (otelProps.testJavaVersion ?: JavaVersion.current()).isCompatibleWith(JavaVersion.VERSION_17)
    }
  }
}

tasks.withType<Test>().configureEach {
  // required on jdk17
  jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
  jvmArgs("-XX:+IgnoreUnrecognizedVMOptions")
  jvmArgs("-Dotel.instrumentation.spring-boot-actuator-autoconfigure.enabled=true")
  jvmArgs("-Dotel.instrumentation.micrometer.enabled=true")
}

tasks.check {
  dependsOn(testing.suites)
}

// spring 6 (spring boot 3) requires java 17
if (otelProps.testLatestDeps) {
  otelJava {
    minJavaVersionSupported.set(JavaVersion.VERSION_17)
  }
}

// spring 6 (spring boot 3) uses slf4j 2.0
if (!otelProps.testLatestDeps) {
  configurations.testRuntimeClasspath {
    resolutionStrategy {
      // requires old logback (and therefore also old slf4j)
      force("ch.qos.logback:logback-classic:1.2.11")
      force("org.slf4j:slf4j-api:1.7.36")
    }
  }
}
