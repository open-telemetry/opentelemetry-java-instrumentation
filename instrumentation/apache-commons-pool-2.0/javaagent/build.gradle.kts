import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.nullaway-conventions")
}

muzzle {
  pass {
    group.set("org.apache.commons")
    module.set("commons-pool2")
    versions.set("[2.0,)")
    assertInverse.set(true)
  }
}

dependencies {
  library("org.apache.commons:commons-pool2:2.0")

  implementation(project(":instrumentation:apache-commons-pool-2.0:library"))

  bootstrap(project(":instrumentation:apache-commons-pool-2.0:bootstrap"))

  testImplementation(project(":instrumentation:apache-commons-pool-2.0:testing"))
}

testing.suites {
  executions("test") {
    val noMetricsTest = "CommonsPoolInstrumentationTest.shouldNotReportExperimentalMetrics"

    configureDefault {
      filter { includeTestsMatching(noMetricsTest) }
    }
    register("Experimental") {
      filter { excludeTestsMatching(noMetricsTest) }
      telemetryConfig("otel.instrumentation.apache-commons-pool.emit-experimental-metrics", "true")
    }
  }
}
