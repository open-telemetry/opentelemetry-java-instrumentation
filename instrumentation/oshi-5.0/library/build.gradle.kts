plugins {
  id("otel.library-instrumentation")
  id("com.google.osdetector")
}

otelJava.moduleName.set("io.opentelemetry.instrumentation.oshi.v5_0")

dependencies {
  library("com.github.oshi:oshi-core:5.0.0")

  testImplementation(project(":instrumentation:oshi-5.0:testing"))
}

if (osdetector.os == "osx" && osdetector.arch == "aarch_64" && !otelProps.testLatestDeps) {
  // 5.5.0 is the first version that works on arm mac
  configurations.testRuntimeClasspath.get().resolutionStrategy.force("com.github.oshi:oshi-core:5.5.0")
}
