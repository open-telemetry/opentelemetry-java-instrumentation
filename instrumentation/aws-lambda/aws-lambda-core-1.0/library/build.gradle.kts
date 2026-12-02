import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.library-instrumentation")
}

dependencies {
  compileOnly("io.opentelemetry:opentelemetry-sdk")
  compileOnly("io.opentelemetry:opentelemetry-sdk-extension-autoconfigure")

  compileOnly("com.google.auto.value:auto-value-annotations")
  annotationProcessor("com.google.auto.value:auto-value")

  library("com.amazonaws:aws-lambda-java-core:1.0.0")

  // We do lightweight parsing of JSON to extract HTTP headers from requests for propagation.
  // This will be commonly needed even for users that don't use events, but luckily it's not too big.
  // Note that Lambda itself uses Jackson, but does not expose it to the function so we need to include
  // it here.
  implementation("com.fasterxml.jackson.core:jackson-core")
  implementation(project(":declarative-config-bridge"))

  testImplementation("io.opentelemetry.contrib:opentelemetry-aws-xray-propagator")
  testImplementation("io.opentelemetry:opentelemetry-sdk-extension-autoconfigure")
  testImplementation("io.opentelemetry:opentelemetry-sdk-extension-declarative-config")
  testImplementation("io.opentelemetry:opentelemetry-extension-trace-propagators")

  testImplementation(project(":instrumentation:aws-lambda:aws-lambda-core-1.0:testing"))
  testImplementation("uk.org.webcompere:system-stubs-jupiter")
}

testing.suites {
  register<JvmTestSuite>("version12Test") {
    sources {
      java {
        setSrcDirs(listOf("src/test/java", "src/version12Test/java"))
      }
    }

    dependencies {
      implementation(project())
      implementation(
        "com.amazonaws:aws-lambda-java-core:${baseVersion("1.2.1").orLatest()}"
      )
    }

    project.configurations.named(sources.implementationConfigurationName) {
      extendsFrom(configurations["testImplementation"])
    }
    project.configurations.named(sources.runtimeOnlyConfigurationName) {
      extendsFrom(configurations["testRuntimeOnly"])
    }
  }

  executions("test", "version12Test") {
    configureEach {
      // required on jdk17
      jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
      jvmArgs("--add-opens=java.base/java.util=ALL-UNNAMED")
      jvmArgs("-XX:+IgnoreUnrecognizedVMOptions")
    }
    register("ExceptionSignalLogs") {
      jvmArgs("-Dotel.semconv.exception.signal.preview=logs")
    }
  }
}

tasks.check {
  dependsOn(testing.suites)
}
