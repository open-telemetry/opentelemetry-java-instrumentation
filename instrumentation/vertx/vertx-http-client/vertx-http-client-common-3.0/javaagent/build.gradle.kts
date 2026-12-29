import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
}

dependencies {
  bootstrap(project(":instrumentation:executors:bootstrap"))

  compileOnly("io.vertx:vertx-core:3.0.0")
  compileOnly("io.vertx:vertx-codegen:3.0.0")
  compileOnly("io.vertx:vertx-docgen:3.0.0")
}

testing.suites {
  unitTests {
    dependencies {
      implementation("io.vertx:vertx-core:3.0.0")
      implementation("io.vertx:vertx-codegen:3.0.0")
      implementation("io.vertx:vertx-docgen:3.0.0")
    }
  }
}
