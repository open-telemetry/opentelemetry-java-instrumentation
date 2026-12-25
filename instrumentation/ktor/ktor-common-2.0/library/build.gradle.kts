import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
  id("otel.library-instrumentation")
  id("org.jetbrains.kotlin.jvm")
}

otelJava.moduleName.set("io.opentelemetry.instrumentation.ktor.common.v2_0")
dependencies {
  implementation("io.opentelemetry:opentelemetry-extension-kotlin")
  compileOnly("org.jetbrains.kotlin:kotlin-stdlib-jdk8")
  compileOnly("io.ktor:ktor-client-core:2.0.0")
  compileOnly("io.ktor:ktor-server-core:2.0.0")

  testImplementation("org.jetbrains.kotlin:kotlin-stdlib-jdk8")
  testImplementation("io.ktor:ktor-client-core:2.0.0")
  testImplementation("io.ktor:ktor-client-mock:2.0.0")
  testImplementation("io.ktor:ktor-server-core:2.0.0")
}

kotlin {
  compilerOptions {
    jvmTarget.set(JvmTarget.JVM_1_8)
    languageVersion.set(KotlinVersion.KOTLIN_2_0)
  }
}
