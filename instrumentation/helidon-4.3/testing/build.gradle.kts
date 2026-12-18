plugins {
  id("otel.java-conventions")
}

otelJava {
  minJavaVersionSupported.set(JavaVersion.VERSION_21)
}

if (otelProps.testLatestDeps) {
  java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(27))
  }
}

dependencies {
  api("io.opentelemetry.javaagent:opentelemetry-testing-common")
  implementation("io.helidon.webserver:helidon-webserver:4.3.0")
}
