import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
}

dependencies {
  compileOnly("org.apache.hbase:hbase-client:1.0.0")

  compileOnly("com.google.auto.value:auto-value-annotations")
  annotationProcessor("com.google.auto.value:auto-value")
}

testing.suites {
  unitTests {
    dependencies {
      implementation("org.apache.hbase:hbase-client:1.0.0")
    }
  }
}

tasks.check {
  dependsOn(
    ":instrumentation:hbase:hbase-client-common-1.0:hbase14-testing:check",
    ":instrumentation:hbase:hbase-client-common-1.0:hbase20-testing:check",
    ":instrumentation:hbase:hbase-client-common-1.0:hbase24-testing:check",
  )
}
