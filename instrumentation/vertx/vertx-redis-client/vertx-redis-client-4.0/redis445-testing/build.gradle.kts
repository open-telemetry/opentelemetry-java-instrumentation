import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-testing")
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":instrumentation:vertx:vertx-redis-client:vertx-redis-client-4.0:javaagent"))
      implementation("io.vertx:vertx-redis-client:4.4.5")
    }
  }
}
