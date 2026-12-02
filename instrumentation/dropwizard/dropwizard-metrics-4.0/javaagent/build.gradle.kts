import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.javaagent-instrumentation")
}

muzzle {
  pass {
    group.set("io.dropwizard.metrics")
    module.set("metrics-core")
    versions.set("[4.0.0,)")
    assertInverse.set(true)
  }
}

dependencies {
  library("io.dropwizard.metrics:metrics-core:4.0.0")
}

testing.suites {
  executions("test") {
    configureDefault {
      jvmArgs("-Dotel.instrumentation.dropwizard-metrics.enabled=true")
    }
    register("DefaultDisabled") {
      systemProperty("test.expectInstrumentationDisabled", true)
      systemProperty("collectMetadata", false)
      filter {
        includeTestsMatching("*DefaultDisabledTest")
      }
    }
  }
}
