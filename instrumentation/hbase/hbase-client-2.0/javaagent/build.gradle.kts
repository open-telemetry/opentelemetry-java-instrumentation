import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig
import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.testcontainers-testing")
}

otelJava {
  // HBase 2.0.x test stack uses Subject.getSubject(), which is unsupported on JDK 23+.
  // Cap tests at latest LTS release before JDK 23
  maxJavaVersionForTests.set(JavaVersion.VERSION_21)
}

muzzle {
  pass {
    group.set("org.apache.hbase")
    module.set("hbase-client")
    versions.set("[2.0.0, 2.5.0)")
    assertInverse.set(true)
  }
}

dependencies {
  library("org.apache.hbase:hbase-client:2.0.0")

  implementation(project(":instrumentation:hbase:hbase-client-common-1.0:javaagent"))

  compileOnly("com.google.auto.value:auto-value-annotations")
  annotationProcessor("com.google.auto.value:auto-value")

  testImplementation(project(":instrumentation:hbase:hbase-client-common-1.0:testing"))
  testInstrumentation(project(":instrumentation:hbase:hbase-client-1.0:javaagent"))
  testInstrumentation(project(":instrumentation:hbase:hbase-client-1.4:javaagent"))

  latestDepTestLibrary("org.apache.hbase:hbase-client:2.4.+") // native on-by-default instrumentation after this version
}

testing.suites {
  unitTests {
    dependencies {
      implementation("org.apache.hbase:hbase-client:2.0.0")
      implementation(project(":instrumentation:hbase:hbase-client-common-1.0:javaagent"))
    }
  }

  register<JvmTestSuite>("shadedClientTest") {
    dependencies {
      implementation("org.apache.hbase:hbase-shaded-client:${baseVersion("2.0.0").orLatest("2.4.+")}")
      implementation(project(":instrumentation:hbase:hbase-client-common-1.0:testing"))
    }
  }

  executions("test") {
    register("ExceptionSignalLogs") {
      filter {
        includeTestsMatching("*HbaseClient20Test.testGetTimeout")
      }
      telemetryConfig("otel.semconv.exception.signal.preview", "logs")
    }
  }
}

abstract class HbaseBuildService : BuildService<BuildServiceParameters.None>

// HBase test container binds fixed host ports, disallow running tests in parallel.
gradle.sharedServices.registerIfAbsent("hbaseBuildService", HbaseBuildService::class.java) {
  maxParallelUsages.convention(1)
}

tasks {
  withType<Test>().configureEach {
    usesService(gradle.sharedServices.registrations["hbaseBuildService"].service)
  }

  check {
    dependsOn(testing.suites)
  }

  if (otelProps.denyUnsafe) {
    withType<Test>().configureEach {
      enabled = false
    }
  }
}
