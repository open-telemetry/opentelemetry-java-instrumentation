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
    versions.set("[4.0.0,)")
    assertInverse.set(true)
  }
}

dependencies {
  library("redis.clients:jedis:4.0.0")

  compileOnly("com.google.auto.value:auto-value-annotations")
  annotationProcessor("com.google.auto.value:auto-value")

  implementation(project(":instrumentation:jedis:jedis-common:javaagent"))

  testInstrumentation(project(":instrumentation:jedis:jedis-2.0:javaagent"))
  testInstrumentation(project(":instrumentation:jedis:jedis-3.0:javaagent"))
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":instrumentation:jedis:jedis-common:javaagent"))
      implementation("redis.clients:jedis:4.0.0")
    }
  }

  register<JvmTestSuite>("jedis51Test") {
    sources {
      java {
        setSrcDirs(listOf("src/test/java"))
      }
    }

    dependencies {
      implementation("redis.clients:jedis:5.1.0")
      implementation("org.testcontainers:testcontainers")
    }
  }
}

testing.executions {
  suites("test", "jedis51Test") {
    allExecutions {
      // The integration tests expect 127.0.0.1 rather than an IPv6 loopback address.
      jvmArgs("-Djava.net.preferIPv4Stack=true")
    }
  }

  suite("test") {
    allExecutions {
      systemProperty("testJedis51OrLater", otelProps.testLatestDeps)
    }
  }
  suite("jedis51Test") {
    allExecutions {
      // This suite tests the pinned 5.1.0 dependency even in latest-dependency builds.
      systemProperty("testLatestDeps", false)
      systemProperty("testJedis51OrLater", true)
    }
  }
}

tasks.check {
  dependsOn(testing.suites)
}
