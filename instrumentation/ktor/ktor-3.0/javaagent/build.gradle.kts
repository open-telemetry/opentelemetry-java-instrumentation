import io.opentelemetry.instrumentation.gradle.executions
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  id("org.jetbrains.kotlin.jvm")
  id("otel.javaagent-instrumentation")
}

muzzle {
  pass {
    group.set("io.ktor")
    module.set("ktor-client-core")
    versions.set("[3.0.0,)")
    assertInverse.set(true)
    excludeInstrumentationName("ktor-server")
  }
  pass {
    group.set("io.ktor")
    module.set("ktor-server-core")
    versions.set("[3.0.0,)")
    assertInverse.set(true)
    excludeInstrumentationName("ktor-client")
  }
}

val ktorVersion = "3.0.0"

dependencies {
  library("io.ktor:ktor-client-core:$ktorVersion")
  library("io.ktor:ktor-server-core:$ktorVersion")

  implementation(project(":instrumentation:ktor:ktor-3.0:library"))

  compileOnly("org.jetbrains.kotlin:kotlin-stdlib-jdk8")

  testInstrumentation(project(":instrumentation:netty:netty-4.1:javaagent"))
  testInstrumentation(project(":instrumentation:ktor:ktor-2.0:javaagent"))
  testInstrumentation(project(":instrumentation:kotlinx-coroutines:kotlinx-coroutines-1.0:javaagent"))
  testInstrumentation(project(":instrumentation:opentelemetry-extension-kotlin-1.0:javaagent"))

  testImplementation(project(":instrumentation:ktor:ktor-3.0:testing"))
  testImplementation("org.jetbrains.kotlin:kotlin-stdlib-jdk8")
  testImplementation("io.opentelemetry:opentelemetry-extension-kotlin")

  testLibrary("io.ktor:ktor-server-netty:$ktorVersion")
  testLibrary("io.ktor:ktor-client-cio:$ktorVersion")
}

kotlin {
  compilerOptions {
    jvmTarget.set(JvmTarget.JVM_1_8)
    // generate metadata for Java 1.8 reflection on method parameters, used in @WithSpan tests
    javaParameters = true
  }
}

testing.suites {
  register<JvmTestSuite>("externalJobTest") {
    dependencies {
      implementation("org.jetbrains.kotlin:kotlin-stdlib-jdk8")
      implementation("io.ktor:ktor-server-cio:${baseVersion(ktorVersion).orLatest("+")}")
    }
  }

  // Ktor 3.4.3 changes how SuspendFunctionGun resumes pipeline continuations (KTOR-9431), so
  // rerun the external job tests against it.
  register<JvmTestSuite>("version343Test") {
    dependencies {
      implementation("org.jetbrains.kotlin:kotlin-stdlib-jdk8")
      implementation("io.ktor:ktor-server-cio:${baseVersion("3.4.3").orLatest("+")}")
    }
    sources {
      kotlin {
        setSrcDirs(listOf("src/externalJobTest/kotlin"))
      }
    }
  }
}

testing.executions {
  suite("test") {
    execution("Experimental") {
      jvmArgs("-Dotel.instrumentation.http.server.emit-experimental-telemetry=true")
    }
  }
}

tasks.check {
  dependsOn(testing.suites)
}
