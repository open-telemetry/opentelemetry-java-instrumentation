plugins {
  id("otel.javaagent-instrumentation")
  id("otel.nullaway-conventions")
  id("otel.scala-conventions")
}

val zioVersion = "2.0.0"
val scalaVersion = "2.12"

muzzle {
  pass {
    group.set("dev.zio")
    module.set("zio_2.12")
    versions.set("[2.0.0,)")
    assertInverse.set(true)
  }
  pass {
    group.set("dev.zio")
    module.set("zio_2.13")
    versions.set("[2.0.0,)")
    assertInverse.set(true)
  }
  pass {
    group.set("dev.zio")
    module.set("zio_3")
    versions.set("[2.0.0,)")
    assertInverse.set(true)
  }
}
dependencies {
  library("dev.zio:zio_$scalaVersion:$zioVersion")
  testCompileOnly("org.scala-lang:scala-library:2.12.20")
  testImplementation(project(":instrumentation-annotations"))
}

val testAgent = sourceSets.create("testAgent") {
  compileClasspath += sourceSets.main.get().compileClasspath
}

tasks {
  shadowJar {
    from(testAgent.output)
  }
  test {
    jvmArgs("-Dio.opentelemetry.javaagent.shaded.io.opentelemetry.context.enableStrictContext=false")
  }
}
