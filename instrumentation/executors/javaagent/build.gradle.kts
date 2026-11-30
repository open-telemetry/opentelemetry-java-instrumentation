import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.unitTests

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

  testImplementation(project(":instrumentation:executors:testing"))
  testImplementation("org.scala-lang:scala-library:2.11.12")
  testCompileOnly(project(":instrumentation:executors:bootstrap"))
  testCompileOnly(project(":javaagent-bootstrap"))
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":instrumentation:executors:bootstrap"))
      implementation(project(":javaagent-extension-api"))
    }
  }

  // CompletableFuture behaves differently if ForkJoinPool has no parallelism
  register<JvmTestSuite>("testNoParallelism") {
    sources {
      java {
        setSrcDirs(listOf("src/test/java"))
      }
    }

    dependencies {
      implementation(project(":instrumentation:executors:testing"))
      compileOnly(project(":instrumentation:executors:bootstrap"))
      compileOnly(project(":javaagent-bootstrap"))
    }
  }

  executions("testNoParallelism") {
    configureEach {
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
