import io.opentelemetry.instrumentation.gradle.unitTests

// Shared by the Couchbase 2 and Hystrix javaagent modules; registers no instrumentation itself.
plugins {
  id("otel.javaagent-instrumentation")
}

dependencies {
  library("io.reactivex:rxjava:1.0.7")
}

testing.suites {
  unitTests {
    dependencies {
      implementation("io.reactivex:rxjava:1.0.7")
    }
  }
}
