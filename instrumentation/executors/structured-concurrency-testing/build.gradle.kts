plugins {
  id("otel.javaagent-testing")
}

dependencies {
  testInstrumentation(project(":instrumentation:executors:javaagent"))

  testCompileOnly(project(":instrumentation:executors:bootstrap"))
  testImplementation(project(":instrumentation:executors:testing"))
}

val previewJavaVersion = JavaVersion.toVersion(
  providers.fileContents(rootProject.layout.projectDirectory.file(".java-version")).asText.get().trim()
)

otelJava {
  minJavaVersionSupported.set(previewJavaVersion)
  maxJavaVersionForTests.set(previewJavaVersion)
}

testing.suites {
  named<JvmTestSuite>("test") {
    project.tasks.named<JavaCompile>(sources.compileJavaTaskName) {
      options.compilerArgs.add("--enable-preview")
    }
  }
}

tasks.test {
  jvmArgs("-XX:+IgnoreUnrecognizedVMOptions")
  jvmArgs("--enable-preview")
}
