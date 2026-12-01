import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
}

val testWar = configurations.create("testWar") {
  isCanBeConsumed = false
  isCanBeResolved = true
}

dependencies {
  implementation(project(":instrumentation:runtime-telemetry:library"))

  compileOnly("io.opentelemetry:opentelemetry-sdk-extension-autoconfigure")
  compileOnly("io.opentelemetry:opentelemetry-api-incubator")

  // used to verify jar analyzer package events
  testImplementation("commons-io:commons-io")

  testWar(project(":instrumentation:runtime-telemetry:testing", configuration = "testWar"))
}

testing.suites {
  unitTests {
    dependencies {
      implementation("org.springframework:spring-webmvc:3.1.0.RELEASE")
    }
  }

  executions("unitTests") {
    configureEach {
      inputs.files(testWar)
        .withPropertyName("testWar")
        .withNormalizer(ClasspathNormalizer::class)
      jvmArgumentProviders += CommandLineArgumentProvider {
        listOf("-Dtest.dummy-app-war=${testWar.singleFile.absolutePath}")
      }
    }
  }
}

tasks {
  test {
    jvmArgs(
      "-Dotel.instrumentation.runtime-telemetry.experimental.package-emitter.enabled=true",
      "-Dotel.instrumentation.runtime-telemetry.experimental.package-emitter.jars-per-second=100",
    )
  }
}
