import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.testcontainers-testing")
}

muzzle {
  pass {
    group.set("com.datastax.oss")
    module.set("java-driver-core")
    versions.set("[4.4,)")
    assertInverse.set(true)
  }
  pass {
    group.set("com.datastax.oss")
    module.set("java-driver-core-shaded")
    versions.set("[4.4,)")
    assertInverse.set(true)
  }
  pass {
    group.set("org.apache.cassandra")
    module.set("java-driver-core")
    versions.set("(,)")
  }
}

dependencies {
  implementation(project(":instrumentation:cassandra:cassandra-4.4:library"))

  if (otelProps.testLatestDeps) {
    library("org.apache.cassandra:java-driver-core:4.18.0")
  } else {
    library("com.datastax.oss:java-driver-core:4.4.0")
  }

  compileOnly("com.google.auto.value:auto-value-annotations")
  annotationProcessor("com.google.auto.value:auto-value")

  testImplementation("io.projectreactor:reactor-core:3.4.21")
  testImplementation(project(":instrumentation:cassandra:cassandra-4.4:testing"))

  testInstrumentation(project(":instrumentation:cassandra:cassandra-3.0:javaagent"))
  testInstrumentation(project(":instrumentation:cassandra:cassandra-4.0:javaagent"))
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":instrumentation:cassandra:cassandra-4.4:library"))
      implementation(project(":javaagent-extension-api"))
      implementation("com.datastax.oss:java-driver-core:4.4.0")
    }
  }

  // The response-channel instrumentation must also match the driver's relocated Netty classes.
  mapOf("testShaded" to "4.4.0", "testShadedLatest" to "4.17.0").forEach { (suiteName, version) ->
    register<JvmTestSuite>(suiteName) {
      sources {
        java.setSrcDirs(sourceSets.test.get().java.srcDirs)
        resources.setSrcDirs(sourceSets.test.get().resources.srcDirs)
        compileClasspath += sourceSets.main.get().output
      }
      configurations.named(sources.compileClasspathConfigurationName) {
        extendsFrom(configurations.testCompileClasspath.get())
      }
      configurations.named(sources.runtimeClasspathConfigurationName) {
        extendsFrom(configurations.testRuntimeClasspath.get())
        resolutionStrategy.dependencySubstitution {
          substitute(module("com.datastax.oss:java-driver-core"))
            .using(module("com.datastax.oss:java-driver-core-shaded:$version"))
          substitute(module("org.apache.cassandra:java-driver-core"))
            .using(module("com.datastax.oss:java-driver-core-shaded:$version"))
        }
      }
    }
  }

  executions("testShaded", "testShadedLatest") {
    configureEach {
      if (otelProps.denyUnsafe) {
        systemProperty("com.datastax.oss.driver.shaded.netty.noUnsafe", "true")
      }
    }
  }
}

tasks.check {
  dependsOn(testing.suites)
}
