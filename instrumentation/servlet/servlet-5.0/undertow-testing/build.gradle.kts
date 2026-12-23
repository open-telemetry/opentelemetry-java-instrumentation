plugins {
  id("otel.javaagent-testing")
}

dependencies {
  testImplementation("io.undertow:undertow-servlet:2.3.27.Final")
  // newer than the version pulled by undertow, which uses sun.misc.Unsafe and fails with
  // -Dsun.misc.unsafe.memory.access=deny
  testImplementation("org.jboss.threads:jboss-threads:3.9.2")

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
