import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig

plugins {
  id("otel.javaagent-instrumentation")
}

muzzle {
  pass {
    group.set("org.elasticsearch.client")
    module.set("transport")
    versions.set("[5.3.0,6.0.0)")
    // version 8.8.0 depends on elasticsearch:elasticsearch-preallocate which doesn't exist
    excludeDependency("org.elasticsearch:elasticsearch-preallocate")
    assertInverse.set(true)
  }
  pass {
    group.set("org.elasticsearch")
    module.set("elasticsearch")
    versions.set("[5.3.0,6.0.0)")
    // version 8.8.0 depends on elasticsearch:elasticsearch-preallocate which doesn't exist
    excludeDependency("org.elasticsearch:elasticsearch-preallocate")
    assertInverse.set(true)
  }
}

if (otelProps.testLatestDeps) {
  // when running on jdk 21 Elasticsearch53SpringRepositoryTest occasionally fails with timeout
  otelJava {
    maxJavaVersionForTests.set(JavaVersion.VERSION_17)
  }
}

dependencies {
  library("org.elasticsearch.client:transport:5.3.0")

  implementation(project(":instrumentation:elasticsearch:elasticsearch-transport-common-5.0:javaagent"))

  // The 5.0 suite loads this module. Loading 5.0 here would count its expected
  // DocumentRequest Muzzle rejection as a test failure.
  testInstrumentation(project(":instrumentation:elasticsearch:elasticsearch-transport-6.0:javaagent"))
  testInstrumentation(project(":instrumentation:apache-httpasyncclient-4.1:javaagent"))
  testInstrumentation(project(":instrumentation:netty:netty-4.1:javaagent"))
  testInstrumentation(project(":instrumentation:spring:spring-data:spring-data-1.8:javaagent"))

  testImplementation(project(":instrumentation:elasticsearch:elasticsearch-transport-common-5.0:testing"))
  testImplementation("org.apache.logging.log4j:log4j-core:2.11.0")
  testImplementation("org.apache.logging.log4j:log4j-api:2.11.0")

  latestDepTestLibrary("org.elasticsearch.client:transport:5.+") // see elasticsearch-transport-6.0 module
}

testing.suites {
  register<JvmTestSuite>("springDataTest") {
    dependencies {
      // Spring Data Elasticsearch 3.0.0 uses Elasticsearch 5.5.0.
      implementation("org.springframework.data:spring-data-elasticsearch:${baseVersion("3.0.0.RELEASE").orLatest("3.0.+")}")
      implementation("org.elasticsearch.client:transport:${baseVersion("5.5.0").orLatest("5.+")}")
      implementation("org.apache.logging.log4j:log4j-core:2.11.0")
      implementation("org.apache.logging.log4j:log4j-api:2.11.0")
    }
  }

  executions("test") {
    register("Experimental") {
      telemetryConfig("otel.instrumentation.elasticsearch.experimental-span-attributes", "true")
    }
  }

  executions("springDataTest") {
    configureEach {
      systemProperty("testLatestDeps", otelProps.testLatestDeps)
    }
    register("Experimental") {
      telemetryConfig("otel.instrumentation.elasticsearch.experimental-span-attributes", "true")
    }
  }
}

tasks.withType<Test>().configureEach {
  if (otelProps.denyUnsafe) {
    enabled = false
  }
  // required on jdk17
  jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
  jvmArgs("-XX:+IgnoreUnrecognizedVMOptions")
}

tasks.check {
  dependsOn(testing.suites)
}
