import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig

plugins {
  id("otel.javaagent-instrumentation")
}

muzzle {
  pass {
    group.set("com.squareup.okhttp3")
    module.set("okhttp")
    versions.set("[3.0,)")
    assertInverse.set(true)
  }
}

dependencies {
  bootstrap(project(":instrumentation:executors:bootstrap"))

  implementation(project(":instrumentation:okhttp:okhttp-3.0:library"))

  library("com.squareup.okhttp3:okhttp:3.0.0")

  testImplementation(project(":instrumentation:okhttp:okhttp-3.0:testing"))

  testInstrumentation(project(":instrumentation:okhttp:okhttp-2.2:javaagent"))
}

testing.suites {
  register<JvmTestSuite>("legacyDuplexTest") {
    sources {
      java {
        srcDir("src/http2Test/java")
      }
    }
    dependencies {
      implementation("com.squareup.okhttp3:okhttp:3.13.0")
      implementation(project(":instrumentation:okhttp:okhttp-3.0:testing"))
    }
  }

  register<JvmTestSuite>("http2Test") {
    dependencies {
      implementation("com.squareup.okhttp3:okhttp:${baseVersion("3.11.0").orLatest()}")
      if (otelProps.testLatestDeps) {
        compileOnly("com.google.android:annotations:4.1.1.4")
      }
      implementation(project(":instrumentation:okhttp:okhttp-3.0:testing"))
    }
  }

  register<JvmTestSuite>("okhttp4Test") {
    sources {
      java {
        setSrcDirs(listOf("src/test/java"))
      }
    }

    dependencies {
      implementation("com.squareup.okhttp3:okhttp:4.12.0")
      implementation(project(":instrumentation:okhttp:okhttp-3.0:testing"))
    }
  }

  executions {
    register("ExceptionSignalLogs") {
      telemetryConfig("otel.semconv.exception.signal.preview", "logs")
    }
  }
}

tasks.check {
  dependsOn(testing.suites)
}
