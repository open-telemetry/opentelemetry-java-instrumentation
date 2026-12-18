plugins {
  id("otel.javaagent-instrumentation")
  id("otel.nullaway-conventions")
}

muzzle {
  pass {
    group.set("io.activej")
    module.set("activej-http")
    versions.set("[6.0,)")
    assertInverse.set(true)
  }
}

dependencies {
  library("io.activej:activej-http:6.0-rc2")
}

otelJava {
  minJavaVersionSupported.set(JavaVersion.VERSION_17)
}
