import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.javaagent-instrumentation")
}

muzzle {
  pass {
    group.set("io.vertx")
    module.set("vertx-rx-java2")
    versions.set("[3.5.0,)")
    assertInverse.set(true)
  }
}

// The first Vert.x version that uses rx-java 2
val vertxVersion = "3.5.0"

dependencies {
  compileOnly("io.vertx:vertx-web:$vertxVersion")
  compileOnly("io.vertx:vertx-rx-java2:$vertxVersion")

  testInstrumentation(project(":instrumentation:executors:javaagent"))
  testInstrumentation(project(":instrumentation:jdbc:javaagent"))
  testInstrumentation(project(":instrumentation:netty:netty-4.1:javaagent"))
  testInstrumentation(project(":instrumentation:rxjava:rxjava-2.0:javaagent"))
  testInstrumentation(project(":instrumentation:vertx:vertx-http-client:vertx-http-client-3.0:javaagent"))
  testInstrumentation(project(":instrumentation:vertx:vertx-http-client:vertx-http-client-4.0:javaagent"))
  testInstrumentation(project(":instrumentation:vertx:vertx-http-client:vertx-http-client-5.0:javaagent"))
  testInstrumentation(project(":instrumentation:vertx:vertx-sql-client:vertx-sql-client-4.0:javaagent"))
  testInstrumentation(project(":instrumentation:vertx:vertx-sql-client:vertx-sql-client-5.0:javaagent"))
  testInstrumentation(project(":instrumentation:vertx:vertx-web-3.0:javaagent"))
}

val testJavaVersion = otelProps.testJavaVersion ?: JavaVersion.current()

testing.suites {
  named<JvmTestSuite>("test") {
    dependencies {
      val version = baseVersion("3.5.0").orLatest("3.+")
      implementation("org.hsqldb:hsqldb:2.3.4")
      compileOnly("io.vertx:vertx-codegen:$version")
      implementation("io.vertx:vertx-web:$version")
      implementation("io.vertx:vertx-rx-java2:$version")
      implementation("io.vertx:vertx-web-client:$version")
      implementation("io.vertx:vertx-jdbc-client:$version")
      implementation("io.vertx:vertx-circuit-breaker:$version")
    }
  }

  register<JvmTestSuite>("version41Test") {
    dependencies {
      val version = baseVersion("4.1.0").orLatest("4.+")
      implementation("org.hsqldb:hsqldb:2.3.4")
      compileOnly("io.vertx:vertx-codegen:$version")
      implementation("io.vertx:vertx-web:$version")
      implementation("io.vertx:vertx-rx-java2:$version")
      implementation("io.vertx:vertx-web-client:$version")
      implementation("io.vertx:vertx-jdbc-client:$version")
      implementation("io.vertx:vertx-circuit-breaker:$version")
    }
  }

  register<JvmTestSuite>("version5Test") {
    dependencies {
      val version = baseVersion("5.0.0").orLatest()
      implementation("org.hsqldb:hsqldb:2.3.4")
      compileOnly("io.vertx:vertx-codegen:$version")
      implementation("io.vertx:vertx-web:$version")
      implementation("io.vertx:vertx-rx-java2:$version")
      implementation("io.vertx:vertx-web-client:$version")
      implementation("io.vertx:vertx-jdbc-client:$version")
      implementation("io.vertx:vertx-circuit-breaker:$version")
    }
    project.tasks.named<JavaCompile>(sources.compileJavaTaskName) {
      options.release.set(11)
    }
  }
}

testing.executions {
  suite("version5Test") {
    allExecutions {
      if (!testJavaVersion.isCompatibleWith(JavaVersion.VERSION_11)) {
        enabled = false
      }
    }
  }
}

tasks {
  check {
    dependsOn(testing.suites)
  }
}
