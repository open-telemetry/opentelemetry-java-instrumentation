import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-testing")
}

testing.suites {
  unitTests {
    sources {
      java.srcDir("../testing/src/unitTests/java")
      resources.srcDir("../javaagent/src/unitTests/resources")
    }
    dependencies {
      implementation(project(":instrumentation:hbase:hbase-client-common-1.0:javaagent"))
      implementation("org.apache.hbase:hbase-client:${baseVersion("1.4.0").orLatest("1.+")}")
    }
  }
}
