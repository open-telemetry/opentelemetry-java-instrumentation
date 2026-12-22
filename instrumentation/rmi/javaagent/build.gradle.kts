import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.javaagent-instrumentation")
}

muzzle {
  pass {
    coreJdk.set(true)
  }
}

dependencies {
  compileOnly("com.google.auto.value:auto-value-annotations")
  annotationProcessor("com.google.auto.value:auto-value")

  bootstrap(project(":instrumentation:rmi:bootstrap"))

  implementation(project(":javaagent-tooling:javaagent-tooling-java9"))
}

// We cannot use "--release" javac option here because that will forbid importing "sun.rmi" package.
tasks {
  withType<JavaCompile>().configureEach {
    sourceCompatibility = "1.8"
    targetCompatibility = "1.8"
    options.release.set(null as Int?)
  }
}

testing.suites {
  executions("test") {
    val ambientContextTest = "*RmiTest.serverParentSelectionUsesInvocationContext"
    configureEach {
      jvmArgs("-Djava.rmi.server.hostname=127.0.0.1")
    }
    configureDefault {
      filter.excludeTestsMatching(ambientContextTest)
    }
    register("AmbientContext") {
      filter.includeTestsMatching(ambientContextTest)
      // Argument deserialization installs a context outside the agent's propagation hooks.
      jvmArgs("-Dotel.javaagent.experimental.thread-propagation-debugger.enabled=false")
    }
  }
}
