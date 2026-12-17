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
    val emitExperimentalMetrics = "otel.instrumentation.apache-commons-pool.emit-experimental-metrics"
    val moduleEnabled = "otel.instrumentation.apache-commons-pool.enabled"
    val noMetricsTest = "CommonsPoolInstrumentationTest.shouldNotReportExperimentalMetrics"
    val declarativeMetricsTest = "CommonsPoolInstrumentationTest.shouldReportMetricsWithDeclarativeConfig"

    configureDefault {
      filter { includeTestsMatching(noMetricsTest) }
    }
    register("Experimental") {
      filter {
        excludeTestsMatching(noMetricsTest)
        excludeTestsMatching(declarativeMetricsTest)
      }
      telemetryConfig(emitExperimentalMetrics, "true")
    }
    register("DeclarativeConfig") {
      filter { includeTestsMatching(declarativeMetricsTest) }
      jvmArgs("-Dotel.config.file=$projectDir/src/test/resources/declarative-config.yaml")
    }
    register("ModuleEnabledOnly") {
      filter { includeTestsMatching(noMetricsTest) }
      systemProperty(moduleEnabled, "true")
    }
    register("ModuleDisabled") {
      filter { includeTestsMatching(noMetricsTest) }
      systemProperty(emitExperimentalMetrics, "true")
      systemProperty(moduleEnabled, "false")
    }
    register("OutsideAllowlist") {
      filter { includeTestsMatching(noMetricsTest) }
      systemProperty(emitExperimentalMetrics, "true")
      systemProperty("otel.instrumentation.common.default-enabled", "false")
    }
  }
}
