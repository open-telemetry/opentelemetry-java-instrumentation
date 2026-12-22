plugins {
  id("otel.javaagent-testing")
}

dependencies {
  library("io.undertow:undertow-servlet-jakartaee9:2.2.7.Final")

  testInstrumentation(project(":instrumentation:servlet:servlet-5.0:javaagent"))
  testInstrumentation(project(":instrumentation:undertow-1.4:javaagent"))

  testImplementation(project(":instrumentation:servlet:servlet-5.0:testing"))
}

// only the request body capture is covered by this module
tasks.withType<Test>().configureEach {
  filter {
    includeTestsMatching("*requestBodyCapture*")
  }
  jvmArgs("-Dotel.instrumentation.servlet.experimental.capture-request-body.enabled=true")
}
