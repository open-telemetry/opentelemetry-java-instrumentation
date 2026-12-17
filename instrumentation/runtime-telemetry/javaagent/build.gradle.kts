import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig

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
  executions("test") {
    configureDefault {
      filter {
        excludeTestsMatching("*JarAnalyzerInstallerTest")
      }
    }

    register("PackageEmitter") {
      filter {
        includeTestsMatching("*JarAnalyzerInstallerTest")
      }
      include("**/JarAnalyzerInstallerTest.*")
      telemetryConfig("otel.instrumentation.runtime-telemetry.experimental.package-emitter.enabled", "true")
      jvmArgs("-Dotel.instrumentation.runtime-telemetry.experimental.package-emitter.jars-per-second=100")
    }
  }
}
