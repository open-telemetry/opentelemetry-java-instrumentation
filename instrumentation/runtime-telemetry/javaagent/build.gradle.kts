import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
}

dependencies {
  implementation(project(":instrumentation:runtime-telemetry:library"))

  compileOnly("io.opentelemetry:opentelemetry-sdk-extension-autoconfigure")
  compileOnly("io.opentelemetry:opentelemetry-api-incubator")

  // used to verify jar analyzer package events
  testImplementation("commons-io:commons-io")
}

testing.suites {
  unitTests {
    dependencies {
      implementation("org.springframework:spring-webmvc:3.1.0.RELEASE")
    }
  }
}

testing.executions {
  suite("test") {
    defaultExecution {
      jvmArgs(
        "-Dotel.instrumentation.runtime-telemetry.experimental.package-emitter.enabled=true",
        "-Dotel.instrumentation.runtime-telemetry.experimental.package-emitter.jars-per-second=100",
      )
    }
  }
}
