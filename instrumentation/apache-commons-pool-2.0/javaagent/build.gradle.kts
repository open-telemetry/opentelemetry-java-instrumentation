import io.opentelemetry.instrumentation.gradle.executions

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
    configureDefault {
      jvmArgs("-Dotel.instrumentation.apache-commons-pool.enabled=true")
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
