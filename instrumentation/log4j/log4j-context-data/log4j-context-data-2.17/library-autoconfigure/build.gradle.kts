import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.library-instrumentation")
}

base.archivesName.set("${base.archivesName.get()}-autoconfigure")

dependencies {
  compileOnly(project(":javaagent-extension-api"))
  library("org.apache.logging.log4j:log4j-core:2.17.0")

  testImplementation(project(":instrumentation:log4j:log4j-context-data:log4j-context-data-common:testing"))
}

testing.suites {
  executions("test") {
    configureDefault {
      filter {
        excludeTestsMatching("LibraryLog4j2BaggageTest")
        excludeTestsMatching("LibraryLog4j2BaggageReservedKeysTest")
        excludeTestsMatching("LibraryLog4j2LoggingKeysTest")
      }
    }
    register("AddBaggage") {
      filter {
        includeTestsMatching("LibraryLog4j2BaggageTest")
      }
      jvmArgs("-Dotel.instrumentation.log4j-context-data.add-baggage=true")
    }
    register("AddBaggageReservedKeys") {
      filter {
        includeTestsMatching("LibraryLog4j2BaggageReservedKeysTest")
      }
      jvmArgs("-Dotel.instrumentation.log4j-context-data.add-baggage=true")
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
        includeTestsMatching("LibraryLog4j2LoggingKeysTest")
      }
      jvmArgs("-Dotel.instrumentation.common.logging.trace-id-key=trace_id_test")
      jvmArgs("-Dotel.instrumentation.common.logging.span-id-key=span_id_test")
      jvmArgs("-Dotel.instrumentation.common.logging.trace-flags-key=trace_flags_test")
    }
  }
}
