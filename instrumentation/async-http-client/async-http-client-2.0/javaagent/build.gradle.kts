import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
}

muzzle {
  pass {
    group.set("org.asynchttpclient")
    module.set("async-http-client")
    versions.set("[2.0.0,)")
    assertInverse.set(true)
  }
}

dependencies {
  library("org.asynchttpclient:async-http-client:2.0.0")

  testInstrumentation(project(":instrumentation:netty:netty-4.0:javaagent"))
  testInstrumentation(project(":instrumentation:netty:netty-4.1:javaagent"))
  testInstrumentation(project(":instrumentation:async-http-client:async-http-client-1.8:javaagent"))
  testInstrumentation(project(":instrumentation:async-http-client:async-http-client-1.9:javaagent"))
}

val testJavaVersion = otelProps.testJavaVersion ?: JavaVersion.current()

if (!otelProps.testLatestDeps) {
  otelJava {
    // AHC uses Unsafe and so does not run on later java version
    maxJavaVersionForTests.set(JavaVersion.VERSION_1_8)
  }
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":javaagent-bootstrap"))
      implementation(project(":javaagent-extension-api"))
      implementation("org.asynchttpclient:async-http-client:2.0.0")
    }
  }

  if (!otelProps.testLatestDeps) {
    register<JvmTestSuite>("ahc2031Test") {
      sources {
        java.setSrcDirs(listOf("src/test/java"))
      }
      dependencies {
        implementation("org.asynchttpclient:async-http-client:2.0.31")
      }
    }
  }

  executions("test") {
    configureEach {
      systemProperty("testLatestDeps", otelProps.testLatestDeps)
      // async-http-client 3.0 requires java 11
      // We are not using minJavaVersionSupported for latestDepTest because that way the instrumentation
      // gets compiled with java 11 when running latestDepTest. This causes play-mvc-2.4 latest dep tests
      // to fail because they require java 8 and instrumentation compiled with java 11 won't apply.
      if (otelProps.testLatestDeps && testJavaVersion.isJava8) {
        enabled = false
      }
    }
  }

  if (!otelProps.testLatestDeps) {
    executions("ahc2031Test") {
      configureDefault {
        systemProperty("testAhc2031", true)
        filter {
          includeTestsMatching("*AsyncHttpClientCompletableFutureTest.cancelledCompletionFutureWithResponseFilterEndsSpan")
          includeTestsMatching("*AsyncHttpClientCompletableFutureTest.cancelledCompletionFutureWithRequestFilterEndsSpan")
          includeTestsMatching("*AsyncHttpClientCompletableFutureTest.cancelledCompletionFutureEndsSpan")
          includeTestsMatching("*AsyncHttpClientCompletableFutureTest.reentrantHandlerCancellation")
          includeTestsMatching("*AsyncHttpClientCompletableFutureTest.cancelRequestUsesHandler")
          includeTestsMatching("*AsyncHttpClientCompletableFutureTest.sameHandlerDelegatingFutureGetPreservesProtocolMetadata")
          includeTestsMatching("*AsyncHttpClientCompletableFutureTest.nativeCancellationCanReuseHandler")
        }
      }
    }
  }
}

tasks.check {
  dependsOn(testing.suites)
}

// async-http-client 2.0.0 does not work with Netty versions newer than this due to referencing an
// internal file.
configurations.configureEach {
  if ((!otelProps.testLatestDeps || name.startsWith("unitTests")) && !name.contains("muzzle")) {
    resolutionStrategy {
      eachDependency {
        // specifying a fixed version for all libraries with io.netty' group
        if (requested.group == "io.netty" && requested.name != "netty-bom") {
          useVersion(if (name.startsWith("ahc2031Test")) "4.0.45.Final" else "4.0.34.Final")
        }
      }
    }
  }
}
