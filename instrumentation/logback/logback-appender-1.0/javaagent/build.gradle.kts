import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.nullaway-conventions")
}

muzzle {
  pass {
    group.set("ch.qos.logback")
    module.set("logback-classic")
    versions.set("[0.9.16,)")
    assertInverse.set(true)
    excludeInstrumentationModule("io.opentelemetry.javaagent.instrumentation.logback.appender.v1_0.AsyncAppenderInstrumentationModule")
  }
  pass {
    name.set("async")
    group.set("ch.qos.logback")
    module.set("logback-classic")
    versions.set("[1.0.4,)")
    excludeInstrumentationModule("io.opentelemetry.javaagent.instrumentation.logback.appender.v1_0.LogbackInstrumentationModule")
  }
}

dependencies {
  // pin the version strictly to avoid overriding by dependencyManagement versions
  compileOnly("ch.qos.logback:logback-classic") {
    version {
      strictly("1.0.0")
    }
  }
  compileOnly("org.slf4j:slf4j-api") {
    version {
      strictly("1.5.8")
    }
  }

  if (otelProps.testLatestDeps) {
    testImplementation("ch.qos.logback:logback-classic:latest.release")
  } else {
    testImplementation("ch.qos.logback:logback-classic") {
      version {
        strictly("1.0.0")
      }
    }
    testImplementation("org.slf4j:slf4j-api") {
      version {
        strictly("1.7.36")
      }
    }
  }

  bootstrap(project(":instrumentation:logback:bootstrap"))
  implementation(project(":instrumentation:logback:logback-appender-1.0:library"))
  implementation(project(":instrumentation:logback:logback-mdc-1.0:library"))

  testImplementation(project(":instrumentation:logback:logback-appender-1.0:testing"))
  testInstrumentation(project(":instrumentation:logback:logback-mdc-1.0:javaagent"))
}

testing.suites {
  register<JvmTestSuite>("slf4j2ApiTest") {
    dependencies {
      implementation("ch.qos.logback:logback-classic") {
        version {
          strictly(baseVersion("1.3.0").orLatest())
        }
      }
      implementation("org.slf4j:slf4j-api") {
        version {
          strictly(baseVersion("2.0.0").orLatest())
        }
      }
    }
  }

  register<JvmTestSuite>("logstashMarkerTest") {
    dependencies {
      implementation(project(":instrumentation:logback:logback-appender-1.0:testing"))

      implementation("ch.qos.logback:logback-classic") {
        version {
          strictly(baseVersion("1.3.0").orLatest())
        }
      }
      implementation("org.slf4j:slf4j-api") {
        version {
          strictly(baseVersion("2.0.0").orLatest())
        }
      }
      implementation("net.logstash.logback:logstash-logback-encoder") {
        version {
          strictly(baseVersion("3.0").orLatest())
        }
      }
    }
  }

  register<JvmTestSuite>("logstashStructuredArgsTest") {
    dependencies {
      implementation(project(":instrumentation:logback:logback-appender-1.0:testing"))

      implementation("ch.qos.logback:logback-classic") {
        version {
          strictly(baseVersion("1.3.0").orLatest())
        }
      }
      implementation("org.slf4j:slf4j-api") {
        version {
          strictly(baseVersion("2.0.0").orLatest())
        }
      }
      implementation("net.logstash.logback:logstash-logback-encoder") {
        version {
          strictly(baseVersion("6.6").orLatest())
        }
      }
    }
  }

  register<JvmTestSuite>("mdcExportTest") {
    dependencies {
      implementation("ch.qos.logback:logback-classic") {
        version {
          strictly(baseVersion("1.0.0").orLatest())
        }
      }
      if (!otelProps.testLatestDeps) {
        implementation("org.slf4j:slf4j-api") {
          version {
            strictly("1.7.36")
          }
        }
      }
    }
  }

  executions("test") {
    configureDefault {
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental.mdc-attributes.included=key?")
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental.logger-context-attributes.included=key?")
    }
    configureEach {
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental-log-attributes=true")
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental.capture-code-attributes=true")
    }

    register("AfterAppenders") {
      filter.includeTestsMatching("*LogbackTest")
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental.capture-mdc-after-appenders=true")
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental.mdc-attributes.included=key?")
    }

    register("MdcAttributeExclusionsOnly") {
      filter.includeTestsMatching("*LogbackMdcSelectorTest")
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental.mdc-attributes.excluded=request-secret")
      systemProperty("test.mdcExclusionsOnly", "true")
    }

    register("LoggerContextAttributeExclusionsOnly") {
      filter.includeTestsMatching("*LogbackLoggerContextSelectorTest")
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental.logger-context-attributes.excluded=request-secret")
      systemProperty("testLoggerContextConfiguration", "exclude-only")
    }

    register("AllLoggerContextAttributes") {
      filter.includeTestsMatching("*LogbackLoggerContextSelectorTest")
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental.logger-context-attributes.included=*")
      systemProperty("testLoggerContextConfiguration", "all")
    }
  }

  executions("slf4j2ApiTest") {
    configureDefault {
      jvmArgs(
        "-Dotel.instrumentation.common.logging.structured-attributes.included=key*",
        "-Dotel.instrumentation.common.logging.structured-attributes.excluded=*2",
      )
    }
    configureEach {
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental-log-attributes=true")
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental.capture-code-attributes=true")
    }

    register("StructuredAttributesExcludedAll") {
      filter.includeTestsMatching("*LogbackKeyValuePairSelectorTest")
      jvmArgs("-Dotel.instrumentation.common.logging.structured-attributes.excluded=*")
      systemProperty("testKeyValuePairConfiguration", "none")
    }

    register("AfterAppenders") {
      filter.includeTestsMatching("*LogbackLateMdcFailureTest")
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental.capture-mdc-after-appenders=true")
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental.mdc-attributes.included=*")
    }

    register("AfterAppendersWithoutEnrichment") {
      filter.includeTestsMatching("*LogbackLateMdcFailureTest")
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental.capture-mdc-after-appenders=true")
      jvmArgs("-Dotel.instrumentation.logback-mdc.enabled=false")
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental.mdc-attributes.included=*")
    }
  }

  executions("logstashMarkerTest") {
    configureDefault {
      jvmArgs("-Dotel.instrumentation.common.logging.structured-attributes.included=key?")
    }
    configureEach {
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental-log-attributes=true")
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental.capture-code-attributes=true")
    }

    register("AttributeExclusionsOnly") {
      filter.includeTestsMatching("*LogbackLogstashMarkerSelectorTest")
      jvmArgs("-Dotel.instrumentation.common.logging.structured-attributes.excluded=other")
      systemProperty("testLogstashMarkerConfiguration", "exclude-only")
    }

    register("StructuredAttributesExcludedAll") {
      filter.includeTestsMatching("*LogbackLogstashMarkerSelectorTest")
      jvmArgs("-Dotel.instrumentation.common.logging.structured-attributes.excluded=*")
      systemProperty("testLogstashMarkerConfiguration", "none")
    }
  }

  executions("logstashStructuredArgsTest") {
    configureDefault {
      jvmArgs("-Dotel.instrumentation.common.logging.structured-attributes.included=key?")
    }
    configureEach {
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental-log-attributes=true")
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental.capture-code-attributes=true")
    }

    register("AttributeExclusionsOnly") {
      filter.includeTestsMatching("*LogbackLogstashStructuredArgsSelectorTest")
      jvmArgs("-Dotel.instrumentation.common.logging.structured-attributes.excluded=other")
      systemProperty("testLogstashStructuredArgsConfiguration", "exclude-only")
    }

    register("StructuredAttributesExcludedAll") {
      filter.includeTestsMatching("*LogbackLogstashStructuredArgsSelectorTest")
      jvmArgs("-Dotel.instrumentation.common.logging.structured-attributes.excluded=*")
      systemProperty("testLogstashStructuredArgsConfiguration", "none")
    }
  }
  executions("mdcExportTest") {
    configureEach {
      jvmArgs("-Dotel.instrumentation.logback-mdc.add-baggage=true")
      jvmArgs("-Dotel.instrumentation.common.mdc.resource-attributes=service.name")
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental.mdc-attributes.included=*")
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental.mdc-attributes.excluded=secret")
      jvmArgs("-Dotel.service.name=mdc-export-test")
    }

    register("LoggingKeys") {
      jvmArgs("-Dotel.instrumentation.common.logging.trace-id-key=custom_trace_id")
      jvmArgs("-Dotel.instrumentation.common.logging.span-id-key=custom_span_id")
      jvmArgs("-Dotel.instrumentation.common.logging.trace-flags-key=custom_trace_flags")
    }

    register("AfterAppenders") {
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental.capture-mdc-after-appenders=true")
    }

    register("AfterAppendersWithoutEnrichment") {
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental.capture-mdc-after-appenders=true")
      jvmArgs("-Dotel.instrumentation.logback-mdc.enabled=false")
    }

    register("AfterAppendersLoggingKeys") {
      jvmArgs("-Dotel.instrumentation.logback-appender.experimental.capture-mdc-after-appenders=true")
      jvmArgs("-Dotel.instrumentation.common.logging.trace-id-key=custom_trace_id")
      jvmArgs("-Dotel.instrumentation.common.logging.span-id-key=custom_span_id")
      jvmArgs("-Dotel.instrumentation.common.logging.trace-flags-key=custom_trace_flags")
    }
  }
}

tasks.withType<Test>().configureEach {
  jvmArgs("-Dotel.instrumentation.logback-appender.experimental.capture-marker-attribute=true")
}

tasks {
  check {
    dependsOn(testing.suites)
  }
}
