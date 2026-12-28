import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.nullaway-conventions")
}

muzzle {
  pass {
    group.set("org.apache.logging.log4j")
    module.set("log4j-core")
    versions.set("[2.17.0,)")
    assertInverse.set(true)
  }
}

dependencies {
  library("org.apache.logging.log4j:log4j-core:2.17.0")

  implementation(project(":instrumentation:log4j:log4j-context-data:log4j-context-data-2.17:library-autoconfigure"))

  testInstrumentation(project(":instrumentation:log4j:log4j-context-data:log4j-context-data-2.7:javaagent"))

  testImplementation(project(":instrumentation:log4j:log4j-context-data:log4j-context-data-common:testing"))
}

testing.suites {
  register<JvmTestSuite>("structuredLayoutTest") {
    sources.java.srcDir(project(":instrumentation:log4j:log4j-context-data:log4j-context-data-common:testing").file("src/structuredLayoutTest/java"))
    dependencies {
      implementation("org.apache.logging.log4j:log4j-layout-template-json:2.17.0")
    }
  }
}

testing.executions {
  suite("structuredLayoutTest") {
    allExecutions {
      systemProperty("otel.instrumentation.logging.pattern-injection.enabled", "true")
    }
  }

  suite("test") {
    defaultExecution {
      jvmArgs("-Dotel.instrumentation.common.mdc.resource-attributes=service.name,telemetry.sdk.language")
      filter {
        excludeTestsMatching("AutoLog4jBaggageTest")
        excludeTestsMatching("AutoLog4jLoggingKeysTest")
      }
      // Threadlocals are always false if is.webapp is true, so we make sure to override it because as of
      // now testing-common includes jetty / servlet.
      jvmArgs("-Dlog4j2.enable.threadlocals=true")
    }

    execution("PatternInjection") {
      filter { includeTestsMatching("*LogPatternTest") }
      systemProperty("otel.instrumentation.logging.pattern-injection.enabled", "true")
      systemProperty("otel.service.name", "pattern-service")
    }

    // Very different codepaths when threadlocals are enabled or not so we check both.
    // Regression test for https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/2403
    execution("DisableThreadLocals") {
      jvmArgs("-Dotel.instrumentation.common.mdc.resource-attributes=service.name,telemetry.sdk.language")
      filter {
        excludeTestsMatching("AutoLog4jBaggageTest")
        excludeTestsMatching("AutoLog4jLoggingKeysTest")
      }
      jvmArgs("-Dlog4j2.enable.threadlocals=false")
    }

    execution("AddBaggage") {
      jvmArgs("-Dotel.instrumentation.common.mdc.resource-attributes=service.name,telemetry.sdk.language")
      filter {
        includeTestsMatching("AutoLog4jBaggageTest")
      }
      jvmArgs("-Dotel.instrumentation.log4j-context-data.baggage.included=tenant.*,new,shared,request.?")
      jvmArgs("-Dotel.instrumentation.log4j-context-data.baggage.excluded=request.x")
      jvmArgs("-Dlog4j2.enable.threadlocals=true")
    }

    execution("AddBaggageDisableThreadLocals") {
      jvmArgs("-Dotel.instrumentation.common.mdc.resource-attributes=service.name,telemetry.sdk.language")
      filter {
        includeTestsMatching("AutoLog4jBaggageTest")
      }
      jvmArgs("-Dotel.instrumentation.log4j-context-data.baggage.included=tenant.*,new,shared,request.?")
      jvmArgs("-Dotel.instrumentation.log4j-context-data.baggage.excluded=request.x")
      jvmArgs("-Dlog4j2.enable.threadlocals=false")
    }

    execution("AddBaggageGarbageFree") {
      jvmArgs("-Dotel.instrumentation.common.mdc.resource-attributes=service.name,telemetry.sdk.language")
      filter {
        includeTestsMatching("AutoLog4jBaggageTest")
        excludeTestsMatching("AutoLog4jBaggageTest.filtersBaggageByKey")
      }
      jvmArgs("-Dotel.instrumentation.log4j-context-data.baggage.included=*")
      jvmArgs("-Dlog4j2.enable.threadlocals=true")
      jvmArgs("-Dlog4j2.garbagefreeThreadContextMap=true")
    }

    execution("LoggingKeys") {
      jvmArgs("-Dotel.instrumentation.common.mdc.resource-attributes=service.name,telemetry.sdk.language")
      filter {
        includeTestsMatching("AutoLog4jLoggingKeysTest")
      }
      jvmArgs("-Dotel.instrumentation.common.logging.trace-id-key=trace_id_test")
      jvmArgs("-Dotel.instrumentation.common.logging.span-id-key=span_id_test")
      jvmArgs("-Dotel.instrumentation.common.logging.trace-flags-key=trace_flags_test")
      jvmArgs("-Dlog4j2.enable.threadlocals=true")
    }
  }
}

tasks {
  withType<Test>().configureEach {
    jvmArgs("-Dlog4j2.is.webapp=false")
  }

  check {
    dependsOn(testing.suites)
  }
}

// Append after the javaagent-testing convention's default argument provider.
afterEvaluate {
  tasks.withType<Test>().configureEach {
    if (name == "structuredLayoutTest") {
      jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf("-Dotel.javaagent.testing.additional-library-ignores.enabled=true")
      })
    }
  }
}
