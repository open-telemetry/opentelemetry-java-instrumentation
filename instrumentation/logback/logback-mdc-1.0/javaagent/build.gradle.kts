import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.javaagent-instrumentation")
}

muzzle {
  pass {
    group.set("ch.qos.logback")
    module.set("logback-classic")
    versions.set("[1.0.0,1.2.3]")
  }
}

testing.suites {
  register<JvmTestSuite>("addBaggageTest")
  register<JvmTestSuite>("loggingKeysTest")

  withType(JvmTestSuite::class) {
    dependencies {
      implementation("ch.qos.logback:logback-classic") {
        version {
          strictly(baseVersion("1.0.0").orLatest())
        }
      }
      if (!otelProps.testLatestDeps) {
        implementation("org.slf4j:slf4j-api") {
          version {
            strictly("1.6.4")
          }
        }
      }

      implementation(project(":instrumentation:logback:logback-mdc-1.0:testing"))
      implementation(project(":instrumentation:logback:logback-mdc-1.0:javaagent"))
    }
  }
}

testing.executions {
  suite("test") {
    allExecutions {
      jvmArgs("-Dotel.instrumentation.common.mdc.resource-attributes=service.name,telemetry.sdk.language")
    }
  }

  suite("addBaggageTest") {
    allExecutions {
      jvmArgs("-Dotel.instrumentation.logback-mdc.add-baggage=true")
    }
  }

  suite("loggingKeysTest") {
    allExecutions {
      jvmArgs("-Dotel.instrumentation.common.logging.trace-id-key=trace_id_test")
      jvmArgs("-Dotel.instrumentation.common.logging.span-id-key=span_id_test")
      jvmArgs("-Dotel.instrumentation.common.logging.trace-flags-key=trace_flags_test")
    }
  }
}

dependencies {
  bootstrap(project(":instrumentation:logback:bootstrap"))
  implementation(project(":instrumentation:logback:logback-mdc-1.0:library"))

  // pin the version strictly to avoid overriding by dependencyManagement versions
  compileOnly("ch.qos.logback:logback-classic") {
    version {
      strictly("1.0.0")
    }
  }
  compileOnly("org.slf4j:slf4j-api") {
    version {
      strictly("1.6.4")
    }
  }
}

tasks {
  named("check") {
    dependsOn(testing.suites)
  }
}
