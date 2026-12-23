import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.testcontainers-testing")
}

muzzle {
  pass {
    group.set("com.datastax.oss")
    module.set("java-driver-core")
    versions.set("[4.0,4.4)")
    assertInverse.set(true)
  }
  pass {
    group.set("com.datastax.oss")
    module.set("java-driver-core-shaded")
    versions.set("[4.0,4.4)")
    assertInverse.set(true)
  }
}

dependencies {
  library("com.datastax.oss:java-driver-core:4.0.0")
  latestDepTestLibrary("com.datastax.oss:java-driver-core:4.3.+") // see cassandra-4.4 module

  compileOnly("com.google.auto.value:auto-value-annotations")
  annotationProcessor("com.google.auto.value:auto-value")

  testImplementation(project(":instrumentation:cassandra:cassandra-common-4.0:testing"))

  testInstrumentation(project(":instrumentation:cassandra:cassandra-3.0:javaagent"))
  testInstrumentation(project(":instrumentation:cassandra:cassandra-4.4:javaagent"))
}

// Run these tests with the shaded driver because the response-channel instrumentation
// must also match and work with the driver's relocated Netty classes.
fun shadedRuntimeClasspath(name: String, version: String) = configurations.create(name) {
  isCanBeConsumed = false
  isCanBeResolved = true
  extendsFrom(configurations.testRuntimeClasspath.get())
  resolutionStrategy.dependencySubstitution {
    substitute(module("com.datastax.oss:java-driver-core"))
      .using(module("com.datastax.oss:java-driver-core-shaded:$version"))
  }
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":javaagent-extension-api"))
      // SniEndPoint arrived in driver 4.3; test reflective detection against that version.
      implementation("com.datastax.oss:java-driver-core:4.3.1")
    }
  }
}

testing.executions {
  suite("test") {
    mapOf("Shaded" to "4.0.0", "ShadedLatest" to "4.3.1").forEach { (suffix, version) ->
      val shadedClasspath = shadedRuntimeClasspath("test${suffix}RuntimeClasspath", version)
      execution(suffix) {
        classpath = files(sourceSets.test.get().output, shadedClasspath)
        if (otelProps.denyUnsafe) {
          systemProperty("com.datastax.oss.driver.shaded.netty.noUnsafe", "true")
        }
      }
    }
  }
}
