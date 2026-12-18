import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig
import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.testcontainers-testing")
}

muzzle {
  pass {
    group.set("org.influxdb")
    module.set("influxdb-java")
    versions.set("[2.4,)")
    assertInverse.set(true)
  }
}

dependencies {
  library("org.influxdb:influxdb-java:2.4")
  // version214Test covers the latest client.
  latestDepTestLibrary("org.influxdb:influxdb-java:2.4") // see test suite below

  compileOnly("com.google.auto.value:auto-value-annotations")
  annotationProcessor("com.google.auto.value:auto-value")

  testInstrumentation(project(":instrumentation:okhttp:okhttp-3.0:javaagent"))
}

testing.suites {
  unitTests {
    dependencies {
      implementation("org.influxdb:influxdb-java:2.4")
    }
  }

  register<JvmTestSuite>("version29Test") {
    dependencies {
      implementation("org.influxdb:influxdb-java:2.9")
    }
  }

  register<JvmTestSuite>("version213Test") {
    sources.java.setSrcDirs(listOf("src/version29Test/java"))
    dependencies {
      implementation("org.influxdb:influxdb-java:2.13")
    }
  }

  register<JvmTestSuite>("version214Test") {
    sources.java.srcDir("src/version29Test/java")
    dependencies {
      implementation("org.influxdb:influxdb-java:${baseVersion("2.14").orLatest()}")
      implementation("org.testcontainers:testcontainers")
    }
  }

  register<JvmTestSuite>("version225Test") {
    sources.java {
      setSrcDirs(listOf("src/version214Test/java"))
      include("**/InfluxDbQueryLifecycleTest.java")
    }
    dependencies {
      implementation("org.influxdb:influxdb-java:2.25")
    }
  }

  executions("version214Test") {
    configureEach {
      systemProperty("testLatestDeps", otelProps.testLatestDeps)
    }

    configureDefault {
      filter {
        excludeTestsMatching("InfluxDbQuerySanitizationDisabledTest")
      }
    }

    register("QuerySanitizationDisabled") {
      filter {
        includeTestsMatching("InfluxDbQuerySanitizationDisabledTest")
      }
      telemetryConfig("otel.instrumentation.influxdb.query-sanitization.enabled", "false")
    }
  }

  executions("version225Test") {
    configureEach {
      systemProperty("influxdb.test.client-version", "2.25")
    }
  }
}

tasks {
  withType<Test>().configureEach {
    // we disable the okhttp instrumentation, so we don't need to assert on the okhttp spans
    // from the okhttp instrumentation we need OkHttp3IgnoredTypesConfigurer to fix context leaks
    jvmArgs("-Dotel.instrumentation.okhttp.enabled=false")
  }

  check {
    dependsOn(testing.suites)
  }
}
