import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig

plugins {
  id("otel.javaagent-instrumentation")
}

muzzle {
  // Can't assert inverse because muzzle assumes all instrumentations will fail.
  // Instrumentations in jaxrs-common-2.0 will pass.
  pass {
    group.set("org.apache.cxf")
    module.set("cxf-rt-frontend-jaxrs")
    versions.set("[3.2,4)")
    extraDependency("javax.servlet:javax.servlet-api:3.1.0")
  }
  pass {
    group.set("org.apache.tomee")
    module.set("openejb-cxf-rs")
    // earlier versions of tomee use cxf older than 3.2
    versions.set("(8,)")
    extraDependency("javax.ws.rs:javax.ws.rs-api:2.0")
    extraDependency("javax.servlet:javax.servlet-api:3.1.0")
  }
}

dependencies {
  bootstrap(project(":instrumentation:jaxrs:jaxrs-common:bootstrap"))

  compileOnly("javax.ws.rs:javax.ws.rs-api:2.0")
  compileOnly("javax.servlet:javax.servlet-api:3.1.0")
  library("org.apache.cxf:cxf-rt-frontend-jaxrs:3.2.0")

  implementation(project(":instrumentation:jaxrs:jaxrs-2.0:jaxrs-common-2.0:javaagent"))

  testInstrumentation(project(":instrumentation:jaxrs:jaxrs-2.0:jaxrs-annotations-2.0:javaagent"))
  testInstrumentation(project(":instrumentation:servlet:servlet-3.0:javaagent"))
  testInstrumentation(project(":instrumentation:jetty:jetty-8.0:javaagent"))
  testInstrumentation(project(":instrumentation:jaxrs:jaxrs-2.0:jaxrs-2.0-jersey-2.0:javaagent"))
  testInstrumentation(project(":instrumentation:jaxrs:jaxrs-2.0:jaxrs-2.0-resteasy-3.0:javaagent"))
  testInstrumentation(project(":instrumentation:jaxrs:jaxrs-2.0:jaxrs-2.0-resteasy-3.1:javaagent"))
  testInstrumentation(project(":instrumentation:jaxrs:jaxrs-3.0:jaxrs-3.0-cxf-4.0:javaagent"))
  testInstrumentation(project(":instrumentation:jaxrs:jaxrs-3.0:jaxrs-3.0-jersey-3.0:javaagent"))
  testInstrumentation(project(":instrumentation:jaxrs:jaxrs-3.0:jaxrs-3.0-resteasy-6.0:javaagent"))

  testImplementation(project(":instrumentation:jaxrs:jaxrs-2.0:jaxrs-common-2.0:testing"))
  testImplementation("javax.xml.bind:jaxb-api:2.2.3")
  if (otelProps.testLatestDeps) {
    // The Jakarta 3 test dependency replaces CXF's Jakarta 2.1 artifact, which contains javax classes.
    testRuntimeOnly("javax.ws.rs:javax.ws.rs-api:2.1.1")
  }
  testRuntimeOnly("jakarta.ws.rs:jakarta.ws.rs-api:3.0.0")
  testRuntimeOnly("jakarta.servlet:jakarta.servlet-api:5.0.0")
  testImplementation("org.eclipse.jetty:jetty-webapp:9.4.6.v20170531")

  testLibrary("org.apache.cxf:cxf-rt-transports-http-jetty:3.2.0")
  testLibrary("org.apache.cxf:cxf-rt-ws-policy:3.2.0")

  latestDepTestLibrary("org.eclipse.jetty:jetty-webapp:10.+") // documented limitation
  latestDepTestLibrary("org.apache.cxf:cxf-rt-frontend-jaxrs:3.+") // see jaxrs-3.0-cxf-4.0 module
  latestDepTestLibrary("org.apache.cxf:cxf-rt-transports-http-jetty:3.+") // related dependency
  latestDepTestLibrary("org.apache.cxf:cxf-rt-ws-policy:3.+") // related dependency
}

testing.suites {
  executions("test") {
    configureEach {
      systemProperty("testLatestDeps", otelProps.testLatestDeps)
    }
    register("Experimental") {
      telemetryConfig("otel.instrumentation.common.controller-telemetry.enabled", "true")
      telemetryConfig("otel.instrumentation.jaxrs.experimental-span-attributes", "true")
    }
    register("ControllerTelemetry") {
      telemetryConfig("otel.instrumentation.common.controller-telemetry.enabled", "true")
    }
  }
}
