import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig

plugins {
  id("otel.javaagent-instrumentation")
}

muzzle {
  pass {
    group.set("com.typesafe.play")
    module.set("play_2.11")
    versions.set("[2.4.0,2.6)")
    assertInverse.set(true)
    // versions 2.3.9 and 2.3.10 depends on com.typesafe.netty:netty-http-pipelining:1.1.2
    // which does not exist
    skip("2.3.9", "2.3.10")
  }
  fail {
    group.set("com.typesafe.play")
    module.set("play_2.12")
    versions.set("[,]")
  }
  fail {
    group.set("com.typesafe.play")
    module.set("play_2.13")
    versions.set("[,]")
  }
}

otelJava {
  // Play doesn't work with Java 9+ until 2.6.12
  maxJavaVersionForTests.set(JavaVersion.VERSION_1_8)
}

dependencies {
  compileOnly("com.typesafe.play:play_2.11:2.4.0")

  testInstrumentation(project(":instrumentation:play:play-mvc:play-mvc-2.6:javaagent"))
  testInstrumentation(project(":instrumentation:netty:netty-3.8:javaagent"))
  testInstrumentation(project(":instrumentation:netty:netty-4.0:javaagent"))
  testInstrumentation(project(":instrumentation:netty:netty-4.1:javaagent"))
  testInstrumentation(project(":instrumentation:akka:akka-http-10.0:javaagent"))
  testInstrumentation(project(":instrumentation:async-http-client:async-http-client-1.9:javaagent"))
  testInstrumentation(project(":instrumentation:async-http-client:async-http-client-2.0:javaagent"))
}

testing.suites {
  named<JvmTestSuite>("test") {
    dependencies {
      val version = baseVersion("2.4.0").orLatest("2.4.+")
      implementation("com.typesafe.play:play-java_2.11:$version")
      implementation("com.typesafe.play:play-java-ws_2.11:$version")
      implementation("com.typesafe.play:play-test_2.11:$version")
    }
  }

  register<JvmTestSuite>("play25Test") {
    dependencies {
      implementation("com.typesafe.play:play-java_2.11:${baseVersion("2.5.0").orLatest("2.5.+")}")
      implementation("com.typesafe.play:play-java-ws_2.11:${baseVersion("2.5.0").orLatest()}")
      implementation("com.typesafe.play:play-test_2.11:${baseVersion("2.5.0").orLatest("2.5.+")}")
    }
  }

  executions {
    configureEach {
      telemetryConfig("otel.instrumentation.common.controller-telemetry.enabled", "true")
    }
  }
}

tasks {
  check {
    dependsOn(testing.suites)
  }
}

// play-test depends on websocket-client
configurations.configureEach {
  exclude("org.eclipse.jetty.websocket", "websocket-client")
}

// async-http-client 2.0 does not work with Netty versions newer than this due to referencing an
// internal file.
if (!otelProps.testLatestDeps) {
  configurations.configureEach {
    resolutionStrategy {
      eachDependency {
        // specifying a fixed version for all libraries with io.netty' group
        if (requested.group == "io.netty" && requested.name != "netty-bom" && requested.name != "netty") {
          useVersion("4.0.34.Final")
        }
      }
    }
  }
}
