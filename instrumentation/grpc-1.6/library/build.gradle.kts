import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.library-instrumentation")
  id("otel.animalsniffer-conventions")
}

val grpcVersion = "1.6.0"

dependencies {
  library("io.grpc:grpc-core:$grpcVersion")
  compileOnly("org.codehaus.mojo:animal-sniffer-annotations")

  testLibrary("io.grpc:grpc-netty:$grpcVersion")
  testLibrary("io.grpc:grpc-protobuf:$grpcVersion")
  testLibrary("io.grpc:grpc-services:$grpcVersion")
  testLibrary("io.grpc:grpc-stub:$grpcVersion")

  testImplementation(project(":instrumentation:grpc-1.6:testing"))
}

testing.suites {
  register<JvmTestSuite>("unixSocketTest") {
    dependencies {
      implementation(project())
      implementation("io.netty:netty-transport-native-unix-common:4.1.100.Final")
      implementation("io.grpc:grpc-netty-shaded:1.85.1")
    }
  }
}

testing.executions {
  suite("test") {
    allExecutions {
      // latest dep test occasionally fails because network type is ipv6 instead of the expected ipv4
      // and peer address is 0:0:0:0:0:0:0:1 instead of 127.0.0.1
      jvmArgs("-Djava.net.preferIPv4Stack=true")
    }
    execution("ExceptionSignalLogs") {
      jvmArgs("-Dotel.semconv.exception.signal.preview=logs")
    }
    execution("Experimental") {
      filter {
        includeTestsMatching("GrpcTest.successBlockingStub")
        includeTestsMatching("GrpcStreamingTest.conversation")
        includeTestsMatching("GrpcStreamingTest.streamingErrorReturned")
      }
      systemProperty("test.captureExperimentalSpanAttributes", "true")
      systemProperty(
        "metadataConfig",
        "GrpcTelemetryBuilder.setCaptureExperimentalSpanAttributes(true)",
      )
    }
    execution("MessageEvents") {
      systemProperty("test.emitMessageEvents", "true")
      systemProperty("metadataConfig", "GrpcTelemetryBuilder.setEmitMessageEvents(true)")
    }
  }
}

tasks.check {
  dependsOn(testing.suites)
}

if (!otelProps.testLatestDeps) {
  configurations.testRuntimeClasspath {
    resolutionStrategy {
      eachDependency {
        // early versions of grpc are not compatible with netty 4.1.101.Final
        if (requested.group == "io.netty") {
          useVersion("4.1.100.Final")
        }
      }
    }
  }
}
