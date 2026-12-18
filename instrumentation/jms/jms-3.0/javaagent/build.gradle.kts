import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.testcontainers-testing")
}

muzzle {
  pass {
    group.set("jakarta.jms")
    module.set("jakarta.jms-api")
    versions.set("[3.0.0,)")
    assertInverse.set(true)
  }
  fail {
    group.set("javax.jms")
    module.set("jms-api")
    versions.set("(,)")
  }
  fail {
    group.set("javax.jms")
    module.set("javax.jms-api")
    versions.set("(,)")
  }
}

dependencies {
  implementation(project(":instrumentation:jms:jms-common-1.1:javaagent"))
  bootstrap(project(":instrumentation:jms:jms-common-1.1:bootstrap"))

  library("jakarta.jms:jakarta.jms-api:3.0.0")

  testImplementation("org.apache.activemq:artemis-jakarta-client:2.27.1") {
    if (!otelProps.testLatestDeps) {
      // Use the library() baseline instead of the Jakarta Messaging 3.1.0 API from Artemis.
      exclude(group = "jakarta.jms", module = "jakarta.jms-api")
    }
  }

  testInstrumentation(project(":instrumentation:jms:jms-1.1:javaagent"))
}

otelJava {
  minJavaVersionSupported.set(JavaVersion.VERSION_11)
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":javaagent-bootstrap"))
      implementation(project(":instrumentation:jms:jms-common-1.1:bootstrap"))
      implementation(project(":instrumentation:jms:jms-common-1.1:javaagent"))
      implementation(project(":javaagent-extension-api"))
      implementation("jakarta.jms:jakarta.jms-api:3.0.0")
    }
  }
}
