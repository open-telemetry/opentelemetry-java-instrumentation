plugins {
  id("otel.javaagent-instrumentation")
}

muzzle {
  pass {
    group.set("org.apache.wicket")
    module.set("wicket")
    versions.set("[8.0.0,]")
    assertInverse.set(true)
  }
}

dependencies {
  bootstrap(project(":instrumentation:servlet:servlet-common:bootstrap"))

  library("org.apache.wicket:wicket-core:8.0.0")

  testImplementation(project(":instrumentation:wicket-8.0:testing"))
  testImplementation("org.eclipse.jetty:jetty-server:8.0.0.v20110901")
  testImplementation("org.eclipse.jetty:jetty-servlet:8.0.0.v20110901")

  testInstrumentation(project(":instrumentation:servlet:servlet-3.0:javaagent"))

  latestDepTestLibrary("org.apache.wicket:wicket-core:9.+") // see wicket10-testing module
}

tasks.test {
  // Wicket 9 requires Java 11.
  if (otelProps.testLatestDeps && otelProps.testJavaVersion?.isJava8 == true) {
    enabled = false
  }
}
