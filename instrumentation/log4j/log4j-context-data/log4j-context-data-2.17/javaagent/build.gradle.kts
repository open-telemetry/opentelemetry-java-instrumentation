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

  testInstrumentation(project(":instrumentation:log4j:log4j-context-data:log4j-context-data-2.7:javaagent"))

  testImplementation(project(":instrumentation:log4j:log4j-context-data:log4j-context-data-common:testing"))
}

testing.suites {
  register<JvmTestSuite>("testCustomInjector") {
    dependencies {
      implementation(project(":instrumentation:log4j:log4j-context-data:log4j-context-data-common:testing"))
      implementation("org.apache.logging.log4j:log4j-core:${baseVersion("2.17.0").orLatest("+")}")
    }
  }

  register<JvmTestSuite>("testLoggingKeys") {
    dependencies {
      implementation(project(":instrumentation:log4j:log4j-context-data:log4j-context-data-common:testing"))
      implementation("org.apache.logging.log4j:log4j-core:${baseVersion("2.17.0").orLatest("+")}")
    }
  }

  executions("test") {
    configureEach {
      jvmArgs("-Dotel.instrumentation.common.mdc.resource-attributes=service.name,telemetry.sdk.language")
    }

    configureDefault {
      filter {
        excludeTestsMatching("AutoLog4jBaggageTest")
      }
      // Threadlocals are always false if is.webapp is true, so we make sure to override it because as of
      // now testing-common includes jetty / servlet.
      jvmArgs("-Dlog4j2.enable.threadlocals=true")
    }

    // Very different codepaths when threadlocals are enabled or not so we check both.
    // Regression test for https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/2403
    register("DisableThreadLocals") {
      filter {
        excludeTestsMatching("AutoLog4jBaggageTest")
      }
      jvmArgs("-Dlog4j2.enable.threadlocals=false")
    }

    register("AddBaggage") {
      filter {
        includeTestsMatching("AutoLog4jBaggageTest")
      }
      jvmArgs("-Dotel.instrumentation.log4j-context-data.baggage.included=tenant.*,new,shared,request.?")
      jvmArgs("-Dotel.instrumentation.log4j-context-data.baggage.excluded=request.x")
      jvmArgs("-Dlog4j2.enable.threadlocals=true")
    }

    register("AddBaggageDisableThreadLocals") {
      filter {
        includeTestsMatching("AutoLog4jBaggageTest")
      }
      jvmArgs("-Dotel.instrumentation.log4j-context-data.baggage.included=tenant.*,new,shared,request.?")
      jvmArgs("-Dotel.instrumentation.log4j-context-data.baggage.excluded=request.x")
      jvmArgs("-Dlog4j2.enable.threadlocals=false")
    }

    register("AddBaggageGarbageFree") {
      filter {
        includeTestsMatching("AutoLog4jBaggageTest")
        excludeTestsMatching("AutoLog4jBaggageTest.filtersBaggageByKey")
      }
      jvmArgs("-Dotel.instrumentation.log4j-context-data.baggage.included=*")
      jvmArgs("-Dlog4j2.enable.threadlocals=true")
      jvmArgs("-Dlog4j2.garbagefreeThreadContextMap=true")
    }
  }

  executions("testCustomInjector") {
    configureEach {
      jvmArgs("-Dlog4j2.ContextDataInjector=io.opentelemetry.javaagent.instrumentation.log4j.contextdata.v2_17.CustomInjectorTest\$CustomContextDataInjector")
    }
  }

  executions("testLoggingKeys") {
    configureEach {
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

  named("check") {
    dependsOn(testing.suites)
  }
}
