plugins {
  id("otel.instrumentation-conventions")
  id("io.opentelemetry.instrumentation.muzzle-generation")
  id("io.opentelemetry.instrumentation.muzzle-check")
}

muzzle {
  pass {
    group.set("javax.servlet")
    module.set("javax.servlet-api")
    versions.set("[3.0,)")
    assertInverse.set(true)
  }
  pass {
    group.set("javax.servlet")
    module.set("servlet-api")
    versions.set("[2.2, 3.0)")
    assertInverse.set(true)
  }
}

dependencies {
  compileOnly(project(":bootstrap"))
  compileOnly("javax.servlet:javax.servlet-api:3.0.1")

  add("muzzleBootstrap", project(":bootstrap"))
  add("codegen", "io.opentelemetry.javaagent:opentelemetry-javaagent-tooling:$OPENTELEMETRY_JAVAAGENT_ALPHA_VERSION")
  add("muzzleBootstrap", "io.opentelemetry.instrumentation:opentelemetry-instrumentation-annotations-support:$OPENTELEMETRY_JAVAAGENT_ALPHA_VERSION")
  add("muzzleTooling", "io.opentelemetry.javaagent:opentelemetry-javaagent-extension-api:$OPENTELEMETRY_JAVAAGENT_ALPHA_VERSION")
  add("muzzleTooling", "io.opentelemetry.javaagent:opentelemetry-javaagent-tooling:$OPENTELEMETRY_JAVAAGENT_ALPHA_VERSION")

  testInstrumentation("io.opentelemetry.javaagent.instrumentation:opentelemetry-javaagent-servlet-common:$OPENTELEMETRY_JAVAAGENT_ALPHA_VERSION")
  testInstrumentation("io.opentelemetry.javaagent.instrumentation:opentelemetry-javaagent-servlet-2.2:$OPENTELEMETRY_JAVAAGENT_ALPHA_VERSION")
  testInstrumentation("io.opentelemetry.javaagent.instrumentation:opentelemetry-javaagent-servlet-3.0:$OPENTELEMETRY_JAVAAGENT_ALPHA_VERSION")

  testImplementation("io.opentelemetry.javaagent:opentelemetry-testing-common") {
    exclude("org.eclipse.jetty", "jetty-server")
  }

  testImplementation("com.squareup.okhttp3:okhttp:5.5.1")
  testImplementation("javax.servlet:javax.servlet-api:3.0.1")
  testImplementation("org.eclipse.jetty:jetty-server:8.2.0.v20160908")
  testImplementation("org.eclipse.jetty:jetty-servlet:8.2.0.v20160908")
}

tasks.test {
  systemProperty("test.expectedInstrumentationScopeName", "io.opentelemetry.servlet-3.0")
}
