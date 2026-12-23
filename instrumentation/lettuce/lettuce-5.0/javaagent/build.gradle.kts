import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig
import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.testcontainers-testing")
}

muzzle {
  pass {
    group.set("io.lettuce")
    module.set("lettuce-core")
    versions.set("[5.0.0.RELEASE,)")
    assertInverse.set(true)
  }
}

dependencies {
  library("io.lettuce:lettuce-core:5.0.0.RELEASE")

  implementation(project(":instrumentation:lettuce:lettuce-common:library"))

  testImplementation("io.lettuce:lettuce-core:5.0.0.RELEASE")

  testInstrumentation(project(":instrumentation:reactor:reactor-3.1:javaagent"))
  testInstrumentation(project(":instrumentation:lettuce:lettuce-4.0:javaagent"))

  latestDepTestLibrary("io.lettuce:lettuce-core:5.0.+") // see test suite below
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":instrumentation-api-incubator"))
      implementation(project(":javaagent-extension-api"))
      implementation("io.lettuce:lettuce-core:5.0.0.RELEASE")
    }
  }

  register<JvmTestSuite>("lettuce51Test") {
    sources {
      java {
        setSrcDirs(listOf("src/test/java"))
      }
    }

    dependencies {
      val lettuceVersion = baseVersion("5.1.0.RELEASE").orLatest("5.+")
      implementation("io.lettuce:lettuce-core:$lettuceVersion")
      implementation("org.testcontainers:testcontainers")
    }
  }

  register<JvmTestSuite>("lettuce60Test") {
    sources {
      java {
        setSrcDirs(listOf("src/test/java"))
      }
    }

    dependencies {
      val lettuceVersion = baseVersion("6.0.0.RELEASE").orLatest("6.4.+")
      implementation("io.lettuce:lettuce-core:$lettuceVersion")
      implementation("org.testcontainers:testcontainers")
    }
  }

  register<JvmTestSuite>("lettuce65Test") {
    sources {
      java {
        setSrcDirs(listOf("src/test/java", "src/testLettuce65/java"))
      }
    }

    dependencies {
      val lettuceVersion = baseVersion("6.5.0.RELEASE").orLatest()
      implementation("io.lettuce:lettuce-core:$lettuceVersion")
      implementation("org.testcontainers:testcontainers")
    }
  }
}

testing.executions {
  suite("test") {
    execution("Experimental") {
      telemetryConfig("otel.instrumentation.lettuce.experimental-span-attributes", "true")
    }

    execution("ConnectionTelemetryEnabled") {
      telemetryConfig("otel.instrumentation.lettuce.connection-telemetry.enabled", "true")
    }
  }

  suite("lettuce65Test") {
    execution("ConnectionTelemetryEnabled") {
      filter {
        excludeTestsMatching("LettuceNativeTracingReactiveTest")
      }
      telemetryConfig("otel.instrumentation.lettuce.connection-telemetry.enabled", "true")
    }
  }

  suite("lettuce51Test") {
    defaultExecution {
      if (otelProps.denyUnsafe) {
        // Lettuce 5.1.0 pulls in Reactor 3.2.0, whose RingBuffer accesses sun.misc.Unsafe directly.
        enabled = false
      }
    }
  }
}

tasks {
  check {
    dependsOn(testing.suites)
  }
}
