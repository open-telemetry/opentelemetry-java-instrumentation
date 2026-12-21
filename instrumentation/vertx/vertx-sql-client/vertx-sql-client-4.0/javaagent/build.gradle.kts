import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.testcontainers-testing")
}

muzzle {
  pass {
    group.set("io.vertx")
    module.set("vertx-sql-client")
    versions.set("[4.0.0,5)")
    assertInverse.set(true)
  }
}

dependencies {
  val version = "4.0.0"
  library("io.vertx:vertx-sql-client:$version")
  library("io.vertx:vertx-codegen:$version")

  implementation(project(":instrumentation:vertx:vertx-sql-client:vertx-sql-client-common-4.0:javaagent"))

  testInstrumentation(project(":instrumentation:jdbc:javaagent"))
  testInstrumentation(project(":instrumentation:netty:netty-4.1:javaagent"))
  testInstrumentation(project(":instrumentation:vertx:vertx-sql-client:vertx-sql-client-5.0:javaagent"))

  testLibrary("io.vertx:vertx-pg-client:$version")
  testImplementation("io.vertx:vertx-jdbc-client:$version")
  testImplementation("io.agroal:agroal-pool:1.9")
  testImplementation("org.hsqldb:hsqldb:2.3.4")

  latestDepTestLibrary("io.vertx:vertx-sql-client:4.+") // see vertx-sql-client-5.0 module
  latestDepTestLibrary("io.vertx:vertx-pg-client:4.+") // see vertx-sql-client-5.0 module
  latestDepTestLibrary("io.vertx:vertx-jdbc-client:4.+") // see vertx-sql-client-5.0 module
  latestDepTestLibrary("io.vertx:vertx-codegen:4.+") // see vertx-sql-client-5.0 module
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":instrumentation:vertx:vertx-sql-client:vertx-sql-client-common-4.0:javaagent"))
      implementation(project(":javaagent-extension-api"))
      implementation("io.vertx:vertx-sql-client:4.0.0")
    }
  }

  // pools over a list of servers were added in 4.2, and the module's own tests run against 4.0
  register<JvmTestSuite>("vertx42Test") {
    dependencies {
      implementation("io.vertx:vertx-sql-client:${baseVersion("4.2.0").orLatest("4.+")}")
      implementation("io.vertx:vertx-pg-client:${baseVersion("4.2.0").orLatest("4.+")}")
      implementation("io.vertx:vertx-codegen:${baseVersion("4.2.0").orLatest("4.+")}")
      implementation("org.testcontainers:testcontainers")
    }
  }

  if (!otelProps.testLatestDeps) {
    executions("test", "vertx42Test") {
      // Older Vert.x PostgreSQL clients are affected by JDK-8320431.
      maxJavaVersion = JavaVersion.VERSION_21
    }
  }
}

tasks {
  check {
    dependsOn(testing.suites)
  }
}
