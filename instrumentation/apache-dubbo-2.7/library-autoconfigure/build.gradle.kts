import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.library-instrumentation")
}

dependencies {
  compileOnly("com.google.auto.value:auto-value-annotations")
  annotationProcessor("com.google.auto.value:auto-value")

  library("org.apache.dubbo:dubbo:2.7.0")

  testImplementation(project(":instrumentation:apache-dubbo-2.7:testing"))

  testLibrary("org.apache.dubbo:dubbo-config-api:2.7.0")
  if (otelProps.testLatestDeps) {
    testImplementation("org.apache.dubbo:dubbo-rpc-triple:latest.release")
    // these dependencies should be optional but when running on jdk25 more classes are loaded than
    // on earlier jdk versions and DubboRegistryTest fails with NoClassDefFoundError
    testImplementation("com.alibaba:fastjson:2.0.65")
    testImplementation("com.google.code.gson:gson:2.14.0")
    testImplementation("com.fasterxml.jackson.core:jackson-databind")
    testImplementation("com.fasterxml.jackson.datatype:jackson-datatype-jsr310")
  }
}

testing.suites {
  register<JvmTestSuite>("testClusterInvoker") {
    dependencies {
      implementation(project())
      implementation("org.apache.dubbo:dubbo:${baseVersion("2.7.14").orLatest()}")
    }
  }
  if (!otelProps.testLatestDeps) {
    // Dubbo 2.7.7's zone-aware cluster casts registry invokers to MockClusterInvoker.
    register<JvmTestSuite>("testDubbo277") {
      dependencies {
        implementation(project())
        implementation("org.apache.dubbo:dubbo:2.7.7")
      }
    }
  }

  executions("test") {
    configureEach {
      systemProperty("testLatestDeps", otelProps.testLatestDeps)
    }
  }
}

tasks.withType<Test>().configureEach {
  jvmArgs("-XX:+IgnoreUnrecognizedVMOptions")
  // to suppress non-fatal errors on jdk17
  jvmArgs("--add-opens=java.base/java.math=ALL-UNNAMED")
  // required on jdk17
  jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
}

tasks {
  check {
    dependsOn(testing.suites)
  }
}
