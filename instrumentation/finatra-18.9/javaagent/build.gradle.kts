import io.opentelemetry.instrumentation.gradle.telemetryConfig

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.scala-conventions")
}

muzzle {
  pass {
    group.set("com.twitter")
    module.set("finatra-http_2.11")
    versions.set("[18.9.1,]")
    assertInverse.set(true)
    excludeDependency("io.netty:netty-transport-native-epoll")
  }

  pass {
    group.set("com.twitter")
    module.set("finatra-http_2.12")
    versions.set("[18.9.1,]")
    assertInverse.set(true)
    excludeDependency("io.netty:netty-transport-native-epoll")
  }

  pass {
    group.set("com.twitter")
    module.set("finatra-http-server_2.12")
    versions.set("[21.3.0,]")
    excludeDependency("io.netty:netty-transport-native-epoll")
  }

  pass {
    group.set("com.twitter")
    module.set("finatra-http-server_2.13")
    versions.set("[21.3.0,]")
    excludeDependency("io.netty:netty-transport-native-epoll")
  }
}

// Test suites don't allow excluding transitive dependencies. We use this configuration to declare
// dependency to latest finatra and exclude netty-transport-native-epoll.
val finatraLatest = configurations.create("finatraLatest") {
  isCanBeConsumed = false
  isCanBeResolved = false
}

dependencies {
  library("com.twitter:finatra-http_2.11:18.9.1") {
    exclude("io.netty", "netty-transport-native-epoll")
  }

  testInstrumentation(project(":instrumentation:netty:netty-4.1:javaagent"))

  testImplementation(enforcedPlatform("com.fasterxml.jackson:jackson-bom:2.9.10"))
  testImplementation("io.netty:netty-transport-native-epoll:4.1.51.Final:linux-x86_64")
  // Required for older versions of finatra on JDKs >= 11
  testImplementation("com.sun.activation:javax.activation:1.2.0")

  finatraLatest("com.twitter:finatra-http-server_2.13:latest.release") {
    exclude("io.netty", "netty-transport-native-epoll")
  }
}

testing.suites {
  register<JvmTestSuite>("latestDepTest") {
    dependencies {
      // finatra is included via finatraLatest configuration
      implementation("io.netty:netty-transport-native-epoll:4.1.51.Final:linux-x86_64")
    }

    project.configurations.named(sources.implementationConfigurationName) {
      extendsFrom(configurations["finatraLatest"])
    }
  }
}

tasks {
  if (otelProps.testLatestDeps) {
    // Separate task
    named("test") {
      enabled = false
    }
    named("compileTestScala") {
      enabled = false
    }

    check {
      dependsOn(testing.suites)
    }
  }

  withType<Test>().configureEach {
    // required on jdk17
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
    jvmArgs("-XX:+IgnoreUnrecognizedVMOptions")

    telemetryConfig("otel.instrumentation.common.controller-telemetry.enabled", "true")
  }

  if (otelProps.denyUnsafe) {
    withType<Test>().configureEach {
      enabled = false
    }
  }
}

if (otelProps.testLatestDeps) {
  configurations.named("latestDepTestRuntimeClasspath") {
    resolutionStrategy {
      eachDependency {
        // finatra 24.2.0 doesn't work with jackson 2.20.0
        if (requested.group.startsWith("com.fasterxml.jackson")) {
          useVersion("2.19.2")
        }
      }
    }
  }
}
