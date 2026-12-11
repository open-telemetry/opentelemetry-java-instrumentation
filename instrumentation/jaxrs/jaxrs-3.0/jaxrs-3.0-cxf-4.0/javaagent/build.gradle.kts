import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig

plugins {
  id("otel.javaagent-instrumentation")
}

muzzle {
  pass {
    group.set("org.apache.cxf")
    module.set("cxf-rt-frontend-jaxrs")
    versions.set("[4.0,)")
    assertInverse.set(true)
  }
}

otelJava {
  minJavaVersionSupported.set(JavaVersion.VERSION_11)
  if (otelProps.testLatestDeps) {
    minJavaVersionSupported.set(JavaVersion.VERSION_17)
  }
}

dependencies {
  bootstrap(project(":instrumentation:jaxrs:jaxrs-common:bootstrap"))

  library("org.apache.cxf:cxf-rt-frontend-jaxrs:4.0.0")

  implementation(project(":instrumentation:jaxrs:jaxrs-3.0:jaxrs-common-3.0:javaagent"))

  testInstrumentation(project(":instrumentation:jaxrs:jaxrs-2.0:jaxrs-2.0-cxf-3.2:javaagent"))
  testInstrumentation(project(":instrumentation:jaxrs:jaxrs-3.0:jaxrs-annotations-3.0:javaagent"))
  testInstrumentation(project(":instrumentation:jetty:jetty-11.0:javaagent"))
  testInstrumentation(project(":instrumentation:jetty:jetty-12.0:javaagent"))
  testInstrumentation(project(":instrumentation:tomcat:tomcat-10.0:javaagent"))
  testInstrumentation(project(":instrumentation:undertow-1.4:javaagent"))
  testImplementation(project(":instrumentation:jaxrs:jaxrs-3.0:jaxrs-common-3.0:testing"))
  testImplementation("org.apache.tomcat.embed:tomcat-embed-core:10.1.50")
  testImplementation("org.eclipse.jetty:jetty-webapp:11.0.0")
  // Run both CXF modules with the legacy API visible to the application class loader.
  testRuntimeOnly("javax.servlet:javax.servlet-api:3.1.0")
  testRuntimeOnly("javax.ws.rs:javax.ws.rs-api:2.0")
  testLibrary("org.apache.cxf:cxf-rt-transports-http:4.0.0")
  testLibrary("org.apache.cxf:cxf-rt-transports-http-undertow:4.0.0")
}

testing.suites {
  executions("test") {
    configureEach {
      systemProperty("testLatestDeps", otelProps.testLatestDeps)
    }
    register("ControllerTelemetry") {
      filter {
        includeTestsMatching("*CxfFilterTest")
        includeTestsMatching("*CxfHttpServerTest")
      }
      telemetryConfig("otel.instrumentation.common.controller-telemetry.enabled", "true")
    }
    register("Experimental") {
      filter { includeTestsMatching("*CxfHttpServerTest.shouldHandleAsyncResponse") }
      telemetryConfig("otel.instrumentation.common.controller-telemetry.enabled", "true")
      telemetryConfig("otel.instrumentation.jaxrs.experimental-span-attributes", "true")
    }
  }
}
