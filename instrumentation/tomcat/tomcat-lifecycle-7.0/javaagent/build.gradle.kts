plugins {
  id("otel.javaagent-instrumentation")
}

muzzle {
  pass {
    group.set("org.apache.tomcat.embed")
    module.set("tomcat-embed-core")
    versions.set("[7.0.0,)")
  }
}

dependencies {
  compileOnly("org.apache.tomcat.embed:tomcat-embed-core:7.0.0")

  // tomcat-embed-core < 8.0 doesn't bundle the logging classes (JULI) required to start Tomcat
  testLibrary("org.apache.tomcat.embed:tomcat-embed-core:8.0.41")
}

tasks.test {
  // the instrumentation is disabled by default
  jvmArgs("-Dotel.instrumentation.tomcat-lifecycle.enabled=true")
  jvmArgs("-Dotel.instrumentation.tomcat-lifecycle.experimental-span-attributes=true")
}

// Tomcat 10.1+ requires Java 11
if (otelProps.testLatestDeps) {
  otelJava {
    minJavaVersionSupported.set(JavaVersion.VERSION_11)
  }
}
