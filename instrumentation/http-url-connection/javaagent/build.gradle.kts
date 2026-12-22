import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
}

testing.suites {
  unitTests()
}

muzzle {
  pass {
    coreJdk.set(true)
  }
}
