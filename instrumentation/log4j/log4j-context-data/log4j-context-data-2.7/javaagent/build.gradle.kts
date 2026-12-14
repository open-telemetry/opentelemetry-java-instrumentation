import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.nullaway-conventions")
}

muzzle {
  pass {
    group.set("org.apache.logging.log4j")
    module.set("log4j-core")
    versions.set("[2.7,2.17.0)")
    assertInverse.set(true)
  }
}

dependencies {
  library("org.apache.logging.log4j:log4j-core:2.7")

  testInstrumentation(project(":instrumentation:log4j:log4j-context-data:log4j-context-data-2.17:javaagent"))

  testImplementation(project(":instrumentation:log4j:log4j-context-data:log4j-context-data-common:testing"))

  latestDepTestLibrary("org.apache.logging.log4j:log4j-core:2.16.+") // see log4j-context-data-2.17 module
}

testing.suites {
  executions("test") {
    configureDefault {
      filter {
        excludeTestsMatching("Log4j27BaggageTest")
        excludeTestsMatching("Log4j27BaggageReservedKeysTest")
        excludeTestsMatching("Log4j27LoggingKeysTest")
      }
      jvmArgs("-Dotel.instrumentation.common.mdc.resource-attributes=service.name,telemetry.sdk.language")
    }
    register("AddBaggage") {
      filter {
        includeTestsMatching("Log4j27BaggageTest")
      }
      jvmArgs("-Dotel.instrumentation.log4j-context-data.add-baggage=true")
    }
    register("AddBaggageReservedKeys") {
      filter {
        includeTestsMatching("Log4j27BaggageReservedKeysTest")
      }
      jvmArgs("-Dotel.instrumentation.log4j-context-data.add-baggage=true")
      jvmArgs("-Dlog4j2.enable.threadlocals=true")
      jvmArgs("-Dotel.instrumentation.common.logging.trace-id-key=baggage.trace_id")
      jvmArgs("-Dotel.instrumentation.common.logging.span-id-key=baggage.span_id")
      jvmArgs("-Dotel.instrumentation.common.logging.trace-flags-key=baggage.trace_flags")
      jvmArgs(
        "-Dotel.instrumentation.common.mdc.resource-attributes=baggage.trace_id,baggage.span_id,baggage.trace_flags"
      )
      jvmArgs(
        "-Dotel.resource.attributes=baggage.trace_id=resource-trace,baggage.span_id=resource-span,baggage.trace_flags=resource-flags"
      )
    }
    register("LoggingKeys") {
      filter {
        includeTestsMatching("Log4j27LoggingKeysTest")
      }
      jvmArgs("-Dotel.instrumentation.common.logging.trace-id-key=trace_id_test")
      jvmArgs("-Dotel.instrumentation.common.logging.span-id-key=span_id_test")
      jvmArgs("-Dotel.instrumentation.common.logging.trace-flags-key=trace_flags_test")
    }
  }
}
