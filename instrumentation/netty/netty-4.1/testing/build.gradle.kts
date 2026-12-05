plugins {
  id("otel.java-conventions")
}

dependencies {
  api("io.opentelemetry.javaagent:opentelemetry-testing-common")

  api("io.netty:netty-codec-http:4.1.0.Final")
  api("io.netty:netty-codec-http2:4.1.0.Final")
}
