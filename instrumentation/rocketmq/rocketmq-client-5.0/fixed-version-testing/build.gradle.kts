import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-testing")
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":instrumentation:rocketmq:rocketmq-client-5.0:javaagent"))
      implementation(project(":instrumentation-api"))
      implementation(project(":instrumentation-api-incubator"))
      implementation("org.apache.rocketmq:rocketmq-client-java:5.2.2")
    }
  }
}
