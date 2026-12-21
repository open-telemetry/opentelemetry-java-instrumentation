import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.testcontainers-testing")
}

muzzle {
  pass {
    group.set("org.hibernate.reactive")
    module.set("hibernate-reactive-core")
    versions.set("(,)")
    assertInverse.set(true)
  }
}

dependencies {
  compileOnly("org.hibernate.reactive:hibernate-reactive-core:1.0.0.Final")

  testInstrumentation(project(":instrumentation:netty:netty-4.1:javaagent"))
  testInstrumentation(project(":instrumentation:vertx:vertx-sql-client:vertx-sql-client-4.0:javaagent"))
  testInstrumentation(project(":instrumentation:vertx:vertx-sql-client:vertx-sql-client-5.0:javaagent"))

  compileOnly("io.vertx:vertx-sql-client:4.4.2")
  compileOnly("io.vertx:vertx-codegen:4.4.2")
}

testing.suites {
  named<JvmTestSuite>("test") {
    dependencies {
      implementation("org.testcontainers:testcontainers")
      implementation("org.hibernate.reactive:hibernate-reactive-core:${baseVersion("1.0.0.Final").orLatest("1.+")}")
      implementation("io.vertx:vertx-pg-client:${baseVersion("4.1.5").orLatest("4.+")}")
      compileOnly("io.vertx:vertx-codegen:4.1.5")
    }
  }

  register<JvmTestSuite>("hibernateReactive2Test") {
    dependencies {
      implementation("org.testcontainers:testcontainers")
      implementation(project(":instrumentation:hibernate:hibernate-reactive-1.0:hibernate-reactive-2.0-testing"))
      implementation("org.hibernate.reactive:hibernate-reactive-core:${baseVersion("2.0.0.Final").orLatest("3.+")}")
      implementation("io.vertx:vertx-pg-client:${baseVersion("4.4.2").orLatest("4.+")}")
      compileOnly("io.vertx:vertx-codegen:4.4.2")
    }
    project.tasks.named<JavaCompile>(sources.compileJavaTaskName) {
      options.release.set(11)
    }
  }

  register<JvmTestSuite>("hibernateReactive4Test") {
    dependencies {
      implementation("org.testcontainers:testcontainers")
      implementation(project(":instrumentation:hibernate:hibernate-reactive-1.0:hibernate-reactive-2.0-testing"))
      implementation("org.hibernate.reactive:hibernate-reactive-core:${baseVersion("4.0.0.Final").orLatest()}")
      implementation("io.vertx:vertx-pg-client:${baseVersion("5.0.0").orLatest()}")
      compileOnly("io.vertx:vertx-codegen:4.4.2")
    }
    project.tasks.named<JavaCompile>(sources.compileJavaTaskName) {
      options.release.set(17)
    }
  }

  executions("test") {
    if (!otelProps.testLatestDeps) {
      // Older Vert.x PostgreSQL clients are affected by JDK-8320431.
      maxJavaVersion = JavaVersion.VERSION_21
    }

    configureEach {
      if (otelProps.testLatestDeps) {
        onlyIf {
          javaLauncher.get().metadata.languageVersion.canCompileOrRun(11)
        }
      }
    }
  }

  executions("hibernateReactive2Test") {
    if (!otelProps.testLatestDeps) {
      // Older Vert.x PostgreSQL clients are affected by JDK-8320431.
      maxJavaVersion = JavaVersion.VERSION_21
    }

    configureEach {
      onlyIf {
        javaLauncher.get().metadata.languageVersion.canCompileOrRun(11)
      }
    }
  }

  executions("hibernateReactive4Test") {
    configureEach {
      onlyIf {
        javaLauncher.get().metadata.languageVersion.canCompileOrRun(17)
      }
    }
  }
}

tasks {
  check {
    dependsOn(testing.suites)
  }
}
