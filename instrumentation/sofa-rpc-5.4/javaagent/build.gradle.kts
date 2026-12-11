import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig

plugins {
  id("otel.javaagent-instrumentation")
}

muzzle {
  pass {
    group.set("com.alipay.sofa")
    module.set("sofa-rpc-all")
    versions.set("[5.4.0,)")
    assertInverse.set(true)
  }
}

dependencies {
  implementation(project(":instrumentation:sofa-rpc-5.4:library"))

  library("com.alipay.sofa:sofa-rpc-all:5.4.0")
  testImplementation(project(":instrumentation:sofa-rpc-5.4:testing"))
}

configurations.testRuntimeClasspath {
  resolutionStrategy {
    // requires old logback (and therefore also old slf4j)
    force("ch.qos.logback:logback-classic:1.2.13")
    force("ch.qos.logback:logback-core:1.2.13")
    force("org.slf4j:slf4j-api:1.7.21")
  }
}

testing.suites {
  executions("test") {
    configureEach {
      jvmArgs("-XX:+IgnoreUnrecognizedVMOptions")
      // required on jdk17
      jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
      if (otelProps.denyUnsafe) {
        enabled = false
      }
    }

    register("ExceptionSignalLogs") {
      telemetryConfig("otel.semconv.exception.signal.preview", "logs")
    }
  }
}

tasks.check {
  dependsOn(testing.suites)
}
