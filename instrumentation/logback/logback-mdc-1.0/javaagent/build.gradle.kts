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

  register<JvmTestSuite>("structuredLayoutTest") {
    dependencies {
      implementation("org.slf4j:slf4j-api") {
        version { strictly(baseVersion("1.7.30").orLatest()) }
      }
      implementation("net.logstash.logback:logstash-logback-encoder") {
        version { strictly(baseVersion("6.6").orLatest()) }
      }
    }
  }

  withType(JvmTestSuite::class) {
    val structuredLayoutTest = name == "structuredLayoutTest"
    dependencies {
      implementation("ch.qos.logback:logback-classic") {
        version {
          strictly(baseVersion(if (structuredLayoutTest) "1.2.3" else "1.0.0").orLatest())
        }
      }
      if (!otelProps.testLatestDeps && !structuredLayoutTest) {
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

  executions("test") {
    configureEach {
      systemProperty("testLatestDeps", otelProps.testLatestDeps)
    }
    configureDefault {
      jvmArgs("-Dotel.instrumentation.common.mdc.resource-attributes=service.name,telemetry.sdk.language")
    }
    register("PatternInjection") {
      filter { includeTestsMatching("*LogPatternTest") }
      systemProperty("otel.instrumentation.logging.pattern-injection.enabled", "true")
      systemProperty("otel.service.name", "pattern-service")
    }
    register("PatternInjectionMixedKeys") {
      filter { includeTestsMatching("*LogPatternTest.preservesExplicitConverterForNonPortableKey") }
      environment("OTEL_INSTRUMENTATION_LOGGING_PATTERN_INJECTION_ENABLED", "true")
      systemProperty("otel.instrumentation.common.logging.trace-id-key", "custom,trace")
      systemProperty("otel.instrumentation.common.logging.span-id-key", "otel.span-id_1")
    }
  }

  executions("structuredLayoutTest") {
    configureEach {
      systemProperty("otel.instrumentation.logging.pattern-injection.enabled", "true")
    }
  }
}

testing.executions {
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

// Append after the javaagent-testing convention's default argument provider.
afterEvaluate {
  tasks.withType<Test>().configureEach {
    if (name.startsWith("testPatternInjection") || name == "structuredLayoutTest") {
      jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf("-Dotel.javaagent.testing.additional-library-ignores.enabled=true")
      })
    }
  }
}
