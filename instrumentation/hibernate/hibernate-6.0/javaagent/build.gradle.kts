import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig

plugins {
  id("otel.javaagent-instrumentation")
}

muzzle {
  pass {
    group.set("org.hibernate.orm")
    module.set("hibernate-core")
    versions.set("[6.0.0.Final,)")
    assertInverse.set(true)
  }
}

dependencies {
  library("org.hibernate.orm:hibernate-core:6.0.0.Final")

  implementation(project(":instrumentation:hibernate:hibernate-common-3.3:javaagent"))

  testInstrumentation(project(":instrumentation:jdbc:javaagent"))
  // Added to ensure cross compatibility:
  testInstrumentation(project(":instrumentation:hibernate:hibernate-3.3:javaagent"))
  testInstrumentation(project(":instrumentation:hibernate:hibernate-4.0:javaagent"))
  testInstrumentation(project(":instrumentation:hibernate:hibernate-procedure-call-4.3:javaagent"))

  testImplementation("com.h2database:h2:1.4.197")
  testImplementation("javax.xml.bind:jaxb-api:2.2.11")
  testImplementation("com.sun.xml.bind:jaxb-core:2.2.11")
  testImplementation("com.sun.xml.bind:jaxb-impl:2.2.11")
  testImplementation("javax.activation:activation:1.1.1")
  testImplementation("org.hsqldb:hsqldb:2.0.0")
  testImplementation(project(":instrumentation:hibernate:testing"))
  testLibrary("org.springframework.data:spring-data-jpa:3.0.0")
}

otelJava {
  minJavaVersionSupported.set(JavaVersion.VERSION_11)
}

testing.suites {
  register<JvmTestSuite>("hibernate6Test") {
    dependencies {
      implementation("com.h2database:h2:1.4.197")
      implementation("org.hsqldb:hsqldb:2.0.0")
      implementation(project(":instrumentation:hibernate:testing"))
      implementation("org.hibernate.orm:hibernate-core:${baseVersion("6.0.0.Final").orLatest("6.+")}")
    }
  }

  register<JvmTestSuite>("hibernate7Test") {
    dependencies {
      implementation("com.h2database:h2:1.4.197")
      implementation("org.hsqldb:hsqldb:2.0.0")
      implementation(project(":instrumentation:hibernate:testing"))
      implementation("org.hibernate.orm:hibernate-core:${baseVersion("7.0.0.Final").orLatest("7.+")}")
    }
    project.tasks.named<JavaCompile>(sources.compileJavaTaskName) {
      options.release.set(17)
    }
  }
}

testing.executions {
  val testJavaVersion = otelProps.testJavaVersion ?: JavaVersion.current()

  suite("hibernate6Test") {
    allExecutions {
      jvmArgs("-Dotel.instrumentation.hibernate.enabled=true")
    }

    defaultExecution {
      telemetryConfig("otel.instrumentation.hibernate.experimental-span-attributes", "true")
    }
  }

  suite("hibernate7Test") {
    allExecutions {
      jvmArgs("-Dotel.instrumentation.hibernate.enabled=true")
    }

    allExecutions {
      if (!testJavaVersion.isCompatibleWith(JavaVersion.VERSION_17)) {
        enabled = false
      }
    }
    defaultExecution {
      telemetryConfig("otel.instrumentation.hibernate.experimental-span-attributes", "true")
    }
  }

  suite("test") {
    defaultExecution {
      jvmArgs("-Dotel.instrumentation.hibernate.enabled=true")
    }

    execution("Experimental") {
      jvmArgs("-Dotel.instrumentation.hibernate.enabled=true")
      telemetryConfig("otel.instrumentation.hibernate.experimental-span-attributes", "true")
    }
  }
}

tasks {
  check {
    dependsOn(testing.suites)
  }
}
