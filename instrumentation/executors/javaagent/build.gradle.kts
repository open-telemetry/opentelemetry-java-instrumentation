import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.scala-conventions")
}

muzzle {
  pass {
    coreJdk.set(true)
  }
}

dependencies {
  bootstrap(project(":instrumentation:executors:bootstrap"))
  implementation(project(":instrumentation:executors:javaagent-common"))

  testImplementation(project(":instrumentation:executors:testing"))
  testImplementation("org.scala-lang:scala-library:2.11.12")
  testCompileOnly(project(":instrumentation:executors:bootstrap"))
  testCompileOnly(project(":javaagent-bootstrap"))
}

testing.suites {
  executions("test") {
    // CompletableFuture behaves differently if ForkJoinPool has no parallelism
    register("NoParallelism") {
      filter.includeTestsMatching("io.opentelemetry.javaagent.instrumentation.executors.*")
      systemProperty("java.util.concurrent.ForkJoinPool.common.parallelism", 1)
    }
  }
}

tasks {
  withType<Test>().configureEach {
    // needed for VirtualThreadTest on jdk21
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
    jvmArgs("-XX:+IgnoreUnrecognizedVMOptions")

    jvmArgs(
      "-Dotel.instrumentation.executors.include=io.opentelemetry.javaagent.instrumentation.executors.ExecutorInstrumentationTest\$CustomThreadPoolExecutor,io.opentelemetry.javaagent.instrumentation.executors.ThreadPoolExecutorTest\$RunnableCheckingThreadPoolExecutor"
    )
    jvmArgs("-Djava.awt.headless=true")
  }

  check {
    dependsOn(testing.suites)
  }
}
