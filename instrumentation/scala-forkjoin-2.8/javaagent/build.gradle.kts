import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.scala-conventions")
}

muzzle {
  pass {
    group.set("org.scala-lang")
    module.set("scala-library")
    versions.set("[2.8.0,2.12.0)")
    assertInverse.set(true)
  }
}

dependencies {
  bootstrap(project(":instrumentation:executors:bootstrap"))
  implementation(project(":instrumentation:executors:javaagent-common"))

  library("org.scala-lang:scala-library:2.8.0")

  // scala's ForkJoinPool was turned into an alias in scala 2.12 (which is why muzzle doesn't pass
  // on that version) and was removed completely in scala 2.13
  latestDepTestLibrary("org.scala-lang:scala-library:2.12.+") // no longer applicable

  testImplementation(project(":instrumentation:executors:testing"))
}

testing.suites {
  executions("test") {
    register("ExecutorsDisabled") {
      systemProperty("otel.instrumentation.executors.enabled", "false")
      filter {
        includeTestsMatching("*ExecutorInstrumentationTest.invokeForkJoinTask")
        includeTestsMatching("*ExecutorInstrumentationTest.executeForkJoinTask")
      }
    }
  }
}

tasks.check {
  dependsOn(testing.suites)
}

if (otelProps.denyUnsafe) {
  tasks.withType<Test>().configureEach {
    enabled = false
  }
}
