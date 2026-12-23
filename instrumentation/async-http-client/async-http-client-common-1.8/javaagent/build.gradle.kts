plugins {
  id("otel.javaagent-instrumentation")
}

dependencies {
  compileOnly("com.ning:async-http-client:1.8.0")
}
