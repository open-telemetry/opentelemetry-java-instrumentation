import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.javaagent-instrumentation")
}

muzzle {
  pass {
    group.set("org.apache.tomcat.embed")
    module.set("tomcat-embed-core")
    versions.set("[7.0.0,)")
    assertInverse.set(true)
  }
}

dependencies {
  compileOnly("org.apache.tomcat.embed:tomcat-embed-core:7.0.0")

  // tomcat-embed-core < 8.0 doesn't bundle the logging classes (JULI) required to start Tomcat
  testLibrary("org.apache.tomcat.embed:tomcat-embed-core:8.0.41")
  latestDepTestLibrary("org.apache.tomcat.embed:tomcat-embed-core:latest.release")
}

testing.suites {
  executions("test") {
    configureDefault {
      // the instrumentation is disabled by default
      jvmArgs("-Dotel.instrumentation.tomcat-lifecycle.enabled=true")
      filter {
        excludeTestsMatching("*DefaultEnablementTest")
      }
    }

    register("DefaultDisabled") {
      // enabling the request instrumentation must not enable the opt-in lifecycle instrumentation
      jvmArgs("-Dotel.instrumentation.tomcat.enabled=true")
      filter {
        includeTestsMatching("*DefaultEnablementTest")
      }
    }
  }
}

tasks {
  check {
    dependsOn(testing.suites)
  }
}

// Tomcat 10.1+ requires Java 11
if (otelProps.testLatestDeps) {
  otelJava {
    minJavaVersionSupported.set(JavaVersion.VERSION_11)
  }
}
