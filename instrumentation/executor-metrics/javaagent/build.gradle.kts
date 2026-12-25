import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig

plugins {
  id("otel.javaagent-instrumentation")
}

muzzle {
  pass {
    coreJdk.set(true)
  }
}

dependencies {
  bootstrap(project(":instrumentation:executor-metrics:bootstrap"))

  testImplementation(project(":instrumentation:executor-metrics:testing"))
  testCompileOnly(project(":instrumentation:executor-metrics:bootstrap"))
}

testing.executions {
  suite("test") {
    val normalizationTest = "ThreadPoolExecutorMetricsTest.normalizesExecutorThreadName"

    defaultExecution {
      jvmArgs("-Dotel.instrumentation.executor-metrics.enabled=true")
      jvmArgs("-Dotel.instrumentation.executors.enabled=false")
    }

    execution("AllThreadNameNormalization") {
      filter {
        includeTestsMatching(normalizationTest)
      }
      jvmArgs("-Dotel.instrumentation.executor-metrics.enabled=true")
      jvmArgs("-Dotel.instrumentation.executors.enabled=false")
      telemetryConfig("otel.instrumentation.executor-metrics.experimental.name-normalization", "all")
      systemProperty("test.name-normalization.expected", "all")
    }

    execution("DeclarativeThreadNameNormalization") {
      filter {
        includeTestsMatching(normalizationTest)
      }
      jvmArgs(
        "-Dotel.config.file=$projectDir/src/test/resources/declarative-thread-name-normalization.yaml"
      )
      systemProperty("test.name-normalization.expected", "all")
    }
  }
}

tasks.check {
  dependsOn(testing.suites)
}
