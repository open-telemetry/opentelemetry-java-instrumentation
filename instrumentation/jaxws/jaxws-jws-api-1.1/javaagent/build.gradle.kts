import io.opentelemetry.instrumentation.gradle.executions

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
      jvmArgs("-Dotel.instrumentation.common.controller-telemetry.enabled=true")
      systemProperty("metadataConfig", "otel.instrumentation.common.controller-telemetry.enabled=true")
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
