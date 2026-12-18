plugins {
  id("otel.java-conventions")
  id("otel.nullaway-conventions")
  id("otel.publish-conventions")
}

otelJava.moduleName.set("io.opentelemetry.javaagent.bootstrap")

group = "io.opentelemetry.javaagent"

dependencies {
  implementation(project(":instrumentation-api"))
  implementation(project(":instrumentation-api-incubator"))

  testImplementation("io.opentelemetry.javaagent:opentelemetry-testing-common")
  testImplementation(project(":instrumentation:resources:library"))
}

tasks.withType<Test>().configureEach {
  // required on jdk17
  jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
  jvmArgs("-XX:+IgnoreUnrecognizedVMOptions")
}
