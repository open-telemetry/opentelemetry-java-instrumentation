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
  compileOnly("org.influxdb:influxdb-java:2.4")

  compileOnly("com.google.auto.value:auto-value-annotations")
  annotationProcessor("com.google.auto.value:auto-value")

  testInstrumentation(project(":instrumentation:okhttp:okhttp-3.0:javaagent"))

  // we use methods that weren't present before 2.14 in tests
  testLibrary("org.influxdb:influxdb-java:2.14")
}

testing.suites {
  unitTests {
    dependencies {
      implementation("org.influxdb:influxdb-java:2.4")
    }
  }

  register<JvmTestSuite>("test24") {
    dependencies {
      implementation(project())
      implementation("org.influxdb:influxdb-java:2.4")
      implementation("org.testcontainers:testcontainers")
    }
  }

  mapOf("test225" to "2.25", "test213" to "2.13", "test29" to "2.9").forEach { (suiteName, version) ->
    register<JvmTestSuite>(suiteName) {
      sources {
        java.setSrcDirs(sourceSets.test.get().java.srcDirs)
        resources.setSrcDirs(sourceSets.test.get().resources.srcDirs)
        compileClasspath += sourceSets.main.get().output
      }
      // Compile against the baseline test API, including methods unavailable in older runtimes.
      configurations.named(sources.compileClasspathConfigurationName) {
        extendsFrom(configurations.testCompileClasspath.get())
      }
      configurations.named(sources.runtimeClasspathConfigurationName) {
        extendsFrom(configurations.testRuntimeClasspath.get())
        resolutionStrategy.force("org.influxdb:influxdb-java:$version")
      }
    }
  }

  executions("test") {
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

  executions("test225") {
    configureEach {
      systemProperty("influxdb.test.client-version", "2.25")
      filter {
        includeTestsMatching("InfluxDbQueryLifecycleTest")
      }
    }
  }

  executions("test213", "test29") {
    configureEach {
      include("**/InfluxDbLegacyQueryLifecycleTest.class")
      filter {
        includeTestsMatching("*InfluxDbLegacyQueryLifecycleTest.sameQueryReentrantAsyncQueryDuringChunkedEncodingDoesNotEndOuterQuery")
      }
    }
  }
}

tasks {
  withType<Test>().configureEach {
    // we disable the okhttp instrumentation, so we don't need to assert on the okhttp spans
    // from the okhttp instrumentation we need OkHttp3IgnoredTypesConfigurer to fix context leaks
    jvmArgs("-Dotel.instrumentation.okhttp.enabled=false")
    systemProperty("testLatestDeps", otelProps.testLatestDeps)
  }

  check {
    dependsOn(testing.suites)
  }
}
