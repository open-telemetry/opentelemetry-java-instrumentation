import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.nullaway-conventions")
}

muzzle {
  pass {
    group.set("javax.jws")
    module.set("javax.jws-api")
    versions.set("[1.1,]")
    assertInverse.set(true)
  }
}

dependencies {
  library("javax.jws:javax.jws-api:1.1")
  implementation(project(":instrumentation:jaxws:jaxws-common-2.0:javaagent"))
}

testing.suites {
  executions("test") {
    configureDefault {
      systemProperty("test.expectInstrumentationDisabled", true)
      systemProperty("collectMetadata", false)
      filter {
        includeTestsMatching("*DefaultDisabledTest")
      }
    }
    register("ControllerTelemetry") {
      telemetryConfig("otel.instrumentation.common.controller-telemetry.enabled", "true")
    }
  }
}
