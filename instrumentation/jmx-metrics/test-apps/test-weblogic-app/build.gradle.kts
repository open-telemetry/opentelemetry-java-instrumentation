plugins {
  id("otel.java-conventions")
}

base.archivesName.set("weblogic-testing-app")

description = "Application used for synthetic WebLogic JMX metrics testing"

tasks {
  named<Jar>("jar") {
    manifest {
      attributes(
        "Main-Class" to
          "io.opentelemetry.instrumentation.jmx.weblogictest.WeblogicTestApplication"
      )
    }
  }
}

configurations.create("weblogicTestApp") {
  isCanBeConsumed = true
  isCanBeResolved = false
}

artifacts {
  add("weblogicTestApp", tasks.named("jar"))
}
