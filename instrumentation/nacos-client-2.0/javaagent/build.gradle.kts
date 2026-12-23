import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig
import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.testcontainers-testing")
}

muzzle {
  pass {
    group.set("com.alibaba.nacos")
    module.set("nacos-client")
    versions.set("[2.0.0,)")
    assertInverse.set(true)
  }
}

dependencies {
  library("com.alibaba.nacos:nacos-client:2.0.0")

  testImplementation("org.testcontainers:testcontainers")
}

testing.suites {
  unitTests {
    dependencies {
      implementation("com.alibaba.nacos:nacos-client:2.0.0")
    }
  }
}

testing.executions {
  suite("test") {
    allExecutions {
      jvmArgs("-Dotel.instrumentation.nacos-client.enabled=true")
      // in early 2.0.x versions the config service keeps polling the server after it is shut down,
      // run each test class in its own JVM so that the clients the container tests leave behind
      // can't send spans to the tests that run after them
      forkEvery = 1
      // keep the Nacos client's snapshot, cache and log files out of the user home directory
      val nacosClientDir = layout.buildDirectory.dir("nacos-client").get().asFile.absolutePath
      systemProperty("JM.SNAPSHOT.PATH", nacosClientDir)
      systemProperty("JM.LOG.PATH", nacosClientDir)
      if (otelProps.denyUnsafe) {
        // the protobuf and prometheus classes bundled with the Nacos client access sun.misc.Unsafe
        enabled = false
      }
    }
    execution("Experimental") {
      telemetryConfig("otel.instrumentation.nacos-client.experimental-span-attributes", "true")
    }
    execution("ExceptionSignalLogs") {
      telemetryConfig("otel.semconv.exception.signal.preview", "logs")
    }
  }
}
