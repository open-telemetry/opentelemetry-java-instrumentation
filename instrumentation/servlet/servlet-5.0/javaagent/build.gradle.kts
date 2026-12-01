import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
}

muzzle {
  pass {
    group.set("jakarta.servlet")
    module.set("jakarta.servlet-api")
    versions.set("[5.0.0,)")
    assertInverse.set(true)
  }
}

dependencies {
  api(project(":instrumentation:servlet:servlet-common:javaagent"))
  api(project(":instrumentation:servlet:servlet-5.0:library"))
  bootstrap(project(":instrumentation:servlet:servlet-common:bootstrap"))

  library("jakarta.servlet:jakarta.servlet-api:5.0.0")

  testInstrumentation(project(":instrumentation:servlet:servlet-2.2:javaagent"))
  testInstrumentation(project(":instrumentation:servlet:servlet-3.0:javaagent"))
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":javaagent-extension-api"))
      implementation(project(":instrumentation:servlet:servlet-common:bootstrap"))
      implementation("jakarta.servlet:jakarta.servlet-api:5.0.0")
    }
  }
}

tasks {
  check {
    dependsOn(testing.suites)
  }
}
