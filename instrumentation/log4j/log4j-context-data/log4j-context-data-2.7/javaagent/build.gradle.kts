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
  register<JvmTestSuite>("structuredLayoutTest") {
    sources.java.srcDir(project(":instrumentation:log4j:log4j-context-data:log4j-context-data-common:testing").file("src/structuredLayoutTest/java"))
    dependencies {
      implementation("org.apache.logging.log4j:log4j-layout-template-json:2.14.0")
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
      filter {
        excludeTestsMatching("Log4j27BaggageTest")
        excludeTestsMatching("Log4j27LoggingKeysTest")
      }
      jvmArgs("-Dotel.instrumentation.common.mdc.resource-attributes=service.name,telemetry.sdk.language")
      jvmArgs("-Dotel.resource.attributes=log4j.test.unselected=resource-value")
    }
    listOf("ResourceCollisions", "ResourceCollisionsPatternInjection").forEach { variant ->
      execution(variant) {
        filter { includeTestsMatching("*ResourceCollisionTest") }
        systemProperty("otel.instrumentation.logging.pattern-injection.enabled", variant.endsWith("PatternInjection").toString())
        systemProperty("otel.instrumentation.common.mdc.resource-attributes", "trace_id,span_id,trace_flags,service.name")
        systemProperty("otel.resource.attributes", "trace_id=resource-trace,span_id=resource-span,trace_flags=resource-flags,service.name=resource-service")
      }
    }
    execution("PatternInjection") {
      filter { includeTestsMatching("*LogPatternTest") }
      systemProperty("otel.instrumentation.logging.pattern-injection.enabled", "true")
      systemProperty("otel.service.name", "pattern-service")
    }
    execution("AddBaggage") {
      filter {
        includeTestsMatching("Log4j27BaggageTest")
      }
      jvmArgs("-Dotel.instrumentation.log4j-context-data.baggage.included=tenant.*,new,shared,request.?")
      jvmArgs("-Dotel.instrumentation.log4j-context-data.baggage.excluded=request.x")
      jvmArgs("-Dotel.instrumentation.common.mdc.resource-attributes=service.name,telemetry.sdk.language")
    }
    execution("LoggingKeys") {
      filter {
        includeTestsMatching("Log4j27LoggingKeysTest")
      }
      jvmArgs("-Dotel.instrumentation.common.logging.trace-id-key=trace_id_test")
      jvmArgs("-Dotel.instrumentation.common.logging.span-id-key=span_id_test")
      jvmArgs("-Dotel.instrumentation.common.logging.trace-flags-key=trace_flags_test")
    }
  }
}

tasks.check { dependsOn(testing.suites) }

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
