plugins {
  id("otel.javaagent-testing")
}

dependencies {
  testInstrumentation(project(":instrumentation:http-url-connection:javaagent"))

  testImplementation(project(":testing:testing-common"))
}

tasks {
  test {
    systemProperty("test.expectedInstrumentationScopeName", "io.opentelemetry.http-url-connection")
    jvmArgs(
      "-Dotel.config.file=$projectDir/src/test/resources/declarative-config.yaml"
    )
  }
}
