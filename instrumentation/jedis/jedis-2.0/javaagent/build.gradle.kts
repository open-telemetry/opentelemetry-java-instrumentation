import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.testcontainers-testing")
}

muzzle {
  pass {
    group.set("redis.clients")
    module.set("jedis")
    versions.set("[2.0.0,3.0.0)")
    assertInverse.set(true)

    excludeInstrumentationModule("io.opentelemetry.javaagent.instrumentation.jedis.v2_0.JedisClusterInstrumentationModule")
  }
  pass {
    // instrumentation-docs:ignore - verification only, the directive above is the range we document
    name.set("Jedis cluster instrumentation")
    group.set("redis.clients")
    module.set("jedis")
    versions.set("[2.3.0,3.0.0)")
    assertInverse.set(true)

    excludeInstrumentationModule("io.opentelemetry.javaagent.instrumentation.jedis.v2_0.JedisInstrumentationModule")
  }
}

dependencies {
  library("redis.clients:jedis:2.0.0")

  compileOnly("redis.clients:jedis:2.3.0") // For optional cluster types added in 2.3
  compileOnly("com.google.auto.value:auto-value-annotations")
  annotationProcessor("com.google.auto.value:auto-value")

  implementation(project(":instrumentation:jedis:jedis-common:javaagent"))

  testInstrumentation(project(":instrumentation:jedis:jedis-3.0:javaagent"))
  testInstrumentation(project(":instrumentation:jedis:jedis-4.0:javaagent"))

  latestDepTestLibrary("redis.clients:jedis:2.+") // see jedis-3.0 module
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":instrumentation:jedis:jedis-common:javaagent"))
      implementation(project(":javaagent-extension-api"))
      implementation(project(":instrumentation-api-incubator"))
      implementation("redis.clients:jedis:2.0.0")
    }
  }

  register<JvmTestSuite>("version23Test") {
    dependencies {
      implementation("redis.clients:jedis:2.3.0")
      implementation("org.testcontainers:testcontainers")
    }
  }

  register<JvmTestSuite>("version272Test") {
    dependencies {
      implementation("redis.clients:jedis:2.7.2")
    }
  }

  executions("test") {
    configureEach {
      systemProperty("testLatestDeps", otelProps.testLatestDeps)
    }
  }
}

tasks {
  check {
    dependsOn(testing.suites)
  }
}
