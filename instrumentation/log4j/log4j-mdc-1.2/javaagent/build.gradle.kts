import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.javaagent-instrumentation")
}

muzzle {
  pass {
    group.set("log4j")
    module.set("log4j")
    versions.set("[1.2,)")
    assertInverse.set(true)
  }
}

dependencies {
  // 1.2 introduces MDC and there's no version earlier than 1.2.4 available
  library("log4j:log4j:1.2.4")
}

configurations {
  // In order to test the real log4j library we need to remove the log4j transitive
  // dependency 'log4j-over-slf4j' brought in by :testing:testing-common which would shadow
  // the log4j module under test using a proxy to slf4j instead.
  testImplementation {
    exclude("org.slf4j", "log4j-over-slf4j")
  }

  // See: https://stackoverflow.com/a/9047963/2749853
  testImplementation {
    exclude("javax.jms", "jms")
  }
}

testing.executions {
  suite("test") {
    allExecutions {
      systemProperty("testLatestDeps", otelProps.testLatestDeps)
    }
    defaultExecution {
      jvmArgs("-Dotel.instrumentation.common.mdc.resource-attributes=service.name,telemetry.sdk.language,missing.resource")
      jvmArgs("-Dotel.resource.attributes=unselected.resource=resource value")
    }
    execution("PatternInjection") {
      filter { includeTestsMatching("*LogPatternTest") }
      systemProperty("otel.instrumentation.logging.pattern-injection.enabled", "true")
      systemProperty("otel.service.name", "pattern-service")
    }
    execution("PatternInjectionResourceCollisions") {
      filter { includeTestsMatching("*ResourceCollisionTest") }
      systemProperty("otel.instrumentation.logging.pattern-injection.enabled", "true")
      systemProperty("otel.instrumentation.common.mdc.resource-attributes", "trace_id,span_id,trace_flags,service.name")
      systemProperty("otel.resource.attributes", "trace_id=resource-trace,span_id=resource-span,trace_flags=resource-flags,service.name=resource-service")
    }
    execution("CustomKeys") {
      jvmArgs("-Dotel.instrumentation.common.mdc.resource-attributes=service.name,telemetry.sdk.language,missing.resource")
      jvmArgs("-Dotel.resource.attributes=unselected.resource=resource value")
      jvmArgs("-Dotel.instrumentation.common.logging.trace-id-key=custom.trace_id")
      jvmArgs("-Dotel.instrumentation.common.logging.span-id-key=custom.span_id")
      jvmArgs("-Dotel.instrumentation.common.logging.trace-flags-key=custom.trace_flags")
    }
  }
}
