import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.javaagent-instrumentation")
}

dependencies {
  compileOnly(project(":opentelemetry-api-shaded-for-instrumenting", configuration = "v1_56"))
  compileOnly("io.opentelemetry:opentelemetry-api-incubator")

  implementation(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.0:javaagent"))
  implementation(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.27:javaagent"))
  implementation(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.40:javaagent"))
  implementation(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.42:javaagent"))
  implementation(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.47:javaagent"))
  implementation(project(":instrumentation:opentelemetry-api:opentelemetry-api-1.50:javaagent"))

  testImplementation("io.opentelemetry:opentelemetry-api-incubator")
}

configurations.configureEach {
  if (name == "testRuntimeClasspath" || name == "testCompileClasspath") {
    resolutionStrategy {
      force("io.opentelemetry:opentelemetry-api:1.56.0")
      force("io.opentelemetry:opentelemetry-api-incubator:1.56.0-alpha")
    }
  }
  if (name == "incubatorTestRuntimeClasspath" || name == "incubatorTestCompileClasspath") {
    resolutionStrategy {
      force("io.opentelemetry:opentelemetry-api-incubator:1.67.0-alpha")
    }
  }
  if (name == "stableConfigTestRuntimeClasspath" || name == "stableConfigTestCompileClasspath") {
    resolutionStrategy {
      force("io.opentelemetry:opentelemetry-api:${baseVersion("1.69.0").orLatest("1.+")}")
      force("io.opentelemetry:opentelemetry-api-incubator:${baseVersion("1.69.0-alpha").orLatest("1.+")}")
    }
  }
}

testing.suites {
  register<JvmTestSuite>("incubatorTest") {
    dependencies {
      implementation("io.opentelemetry:opentelemetry-api-incubator:1.67.0-alpha")
    }
  }

  register<JvmTestSuite>("stableConfigTest") {
    dependencies {
      implementation("io.opentelemetry:opentelemetry-api:${baseVersion("1.69.0").orLatest("1.+")}")
      implementation("io.opentelemetry:opentelemetry-api-incubator:${baseVersion("1.69.0-alpha").orLatest("1.+")}")
    }
  }

  executions("test") {
    configureDefault {
      jvmArgs("-Dotel.config.file=$projectDir/src/test/resources/declarative-config.yaml")
    }
  }
  executions("incubatorTest") {
    configureEach {
      jvmArgs("-Dotel.config.file=$projectDir/src/incubatorTest/resources/declarative-config.yaml")
    }
  }
  executions("stableConfigTest") {
    configureEach {
      jvmArgs("-Dotel.config.file=$projectDir/src/test/resources/declarative-config.yaml")
    }
  }
}

tasks.check {
  dependsOn(testing.suites)
}
