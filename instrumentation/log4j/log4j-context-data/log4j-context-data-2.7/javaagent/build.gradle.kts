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
        excludeTestsMatching("Log4j27LoggingKeysTest")
      }
      jvmArgs("-Dotel.instrumentation.common.mdc.resource-attributes=service.name,telemetry.sdk.language")
      jvmArgs("-Dotel.resource.attributes=log4j.test.unselected=resource-value")
    }
    register("AddBaggage") {
      filter {
        includeTestsMatching("Log4j27BaggageTest")
      }
      jvmArgs("-Dotel.instrumentation.log4j-context-data.add-baggage=true")
      jvmArgs("-Dotel.instrumentation.log4j-context-data.baggage.included=baggage_*,new,shared,request.?")
      jvmArgs("-Dotel.instrumentation.log4j-context-data.baggage.excluded=request.x")
      jvmArgs("-Dotel.instrumentation.common.mdc.resource-attributes=service.name,telemetry.sdk.language")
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
