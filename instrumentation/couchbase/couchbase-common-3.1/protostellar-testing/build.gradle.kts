import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-testing")
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":instrumentation:couchbase:couchbase-common-3.1:javaagent"))
      implementation(project(":javaagent-extension-api"))
      implementation("com.couchbase.client:java-client:3.4.3")
    }
  }
}
