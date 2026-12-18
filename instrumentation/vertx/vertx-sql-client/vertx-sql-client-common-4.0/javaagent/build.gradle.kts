import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
}

testing.suites {
  unitTests {
    dependencies {
      implementation("io.vertx:vertx-db2-client:4.0.0")
      implementation("io.vertx:vertx-mysql-client:4.0.0")
      implementation("io.vertx:vertx-mssql-client:4.0.0")
      implementation("io.vertx:vertx-sql-client:4.0.0")
    }
  }

  unitTests("version5UnitTests") {
    dependencies {
      implementation(project(":javaagent-extension-api"))
      implementation("io.vertx:vertx-sql-client:5.0.0")
    }
    project.tasks.named<JavaCompile>(sources.compileJavaTaskName) {
      options.release.set(11)
    }
  }

  executions("version5UnitTests") {
    configureEach {
      val testJavaVersion = otelProps.testJavaVersion ?: JavaVersion.current()
      if (!testJavaVersion.isCompatibleWith(JavaVersion.VERSION_11)) {
        enabled = false
      }
    }
  }
}

dependencies {
  compileOnly("io.vertx:vertx-sql-client:4.0.0")
  compileOnly("io.vertx:vertx-codegen:4.0.0")
}
