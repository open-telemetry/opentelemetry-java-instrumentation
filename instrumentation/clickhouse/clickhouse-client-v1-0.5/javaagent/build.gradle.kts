import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.testcontainers-testing")
}

muzzle {
  pass {
    group.set("com.clickhouse")
    module.set("clickhouse-client")
    versions.set("[0.5.0,)")
    assertInverse.set(true)
  }
}

dependencies {
  implementation(project(":instrumentation:clickhouse:clickhouse-client-common-0.5:javaagent"))
  compileOnly("com.clickhouse:clickhouse-client:0.5.0")

  testLibrary("com.clickhouse:clickhouse-client:0.5.0")
  testLibrary("com.clickhouse:clickhouse-http-client:0.5.0")
  testLibrary("org.apache.httpcomponents.client5:httpclient5:5.2.3")

  testInstrumentation(project(":instrumentation:clickhouse:clickhouse-client-v2-0.8:javaagent"))
}

testing {
  suites {
    unitTests {
      dependencies {
        implementation("com.clickhouse:clickhouse-client:0.5.0")
        implementation("com.clickhouse:clickhouse-http-client:0.5.0")
      }
    }
  }
}
