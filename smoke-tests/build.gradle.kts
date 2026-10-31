import java.time.Duration

plugins {
  id("otel.java-conventions")
  id("otel.testcontainers-testing")
}

description = "smoke-tests"

val appServerSuites = mapOf(
  "payara" to "**/Payara*.*",
  "jetty" to "**/Jetty*.*",
  "liberty" to "**/Liberty*.*",
  "tomcat" to "**/Tomcat*.*",
  "tomee" to "**/Tomee*.*",
  "websphere" to "**/Websphere*.*",
  "wildfly" to "**/Wildfly*.*",
)
val smokeTestSuite = project.findProperty("smokeTestSuite") as String?
evaluationDependsOn(":smoke-tests:images:servlet:servlet-3.0")
evaluationDependsOn(":smoke-tests:images:servlet:servlet-5.0")
val servlet3War = project(":smoke-tests:images:servlet:servlet-3.0").tasks.named<War>("war")
val servlet5War = project(":smoke-tests:images:servlet:servlet-5.0").tasks.named<War>("war")

otelJava {
  minJavaVersionSupported.set(JavaVersion.VERSION_11)
  maxJavaVersionForTests.set(JavaVersion.VERSION_11)
}
val dockerJavaVersion = "3.7.1"
dependencies {
  compileOnly("com.google.auto.value:auto-value-annotations")
  annotationProcessor("com.google.auto.value:auto-value")

  api("io.opentelemetry.javaagent:opentelemetry-testing-common")

  implementation(platform("io.grpc:grpc-bom:1.86.0"))
  implementation("org.slf4j:slf4j-api")
  implementation("io.opentelemetry:opentelemetry-api")
  implementation("io.opentelemetry.proto:opentelemetry-proto")
  implementation("org.testcontainers:testcontainers")
  implementation("com.fasterxml.jackson.core:jackson-databind")
  implementation("com.google.protobuf:protobuf-java-util:4.36.2")
  implementation("io.grpc:grpc-netty-shaded")
  implementation("io.grpc:grpc-protobuf")
  implementation("io.grpc:grpc-stub")

  implementation("com.github.docker-java:docker-java-core:$dockerJavaVersion")
  implementation("com.github.docker-java:docker-java-transport-httpclient5:$dockerJavaVersion")
}

tasks {
  // makes the generated declarative configuration example available on the test classpath, so that
  // DeclarativeConfigurationExampleSmokeTest can verify that the agent starts up with it
  processTestResources {
    dependsOn(servlet3War, servlet5War)
    from(servlet3War.flatMap { it.archiveFile }) {
      into("servlet")
      rename { "servlet-3.0.war" }
    }
    from(servlet5War.flatMap { it.archiveFile }) {
      into("servlet")
      rename { "servlet-5.0.war" }
    }

    from(rootProject.file("docs/declarative-configuration-example.yaml"))
  }

  withType<Test>().configureEach {
    testLogging.showStandardStreams = true

    // this needs to be long enough so that smoke tests that are just running slow don't time out
    timeout.set(Duration.ofMinutes(60))

    // We enable/disable smoke tests based on the java version requests
    // In addition to that we disable them on normal test task to only run when explicitly requested.
    enabled = enabled && gradle.startParameter.taskNames.any { it.startsWith(":smoke-tests:") }

    inputs.property(
      "useWindowsContainers",
      project.providers.systemProperty("os.name")
        .zip(project.providers.environmentVariable("USE_LINUX_CONTAINERS").orElse("")) { os, linux ->
          linux != "1" && os.lowercase().contains("windows")
        },
    )

    val appServerSuite = smokeTestSuite == null || smokeTestSuite in appServerSuites
    when {
      smokeTestSuite == null -> {
        if (name == "testLimitedMatrix" || name == "testAdditionalVariants") {
          include(appServerSuites.values)
        }
      }

      smokeTestSuite in appServerSuites -> include(appServerSuites.getValue(smokeTestSuite!!))

      smokeTestSuite == "other" -> exclude(appServerSuites.values)

      smokeTestSuite == "none" -> exclude("**/*")

      else -> throw GradleException("Unknown smoke test suite: $smokeTestSuite")
    }
    if (name == "testAdditionalVariants" && !appServerSuite) {
      // Non-app-server suites run only in testLimitedMatrix.
      exclude("**/*")
    }
    if (appServerSuite) {
      when (name) {
        "testLimitedMatrix" -> systemProperty("inLimitedMatrix", true)
        "testAdditionalVariants" -> systemProperty("inLimitedMatrix", false)
      }
    }
    val skipOpenJ9 =
      findProperty("skipOpenJ9SmokeTests") == "true" &&
        smokeTestSuite != "websphere"
    if (appServerSuite && skipOpenJ9) {
      exclude("**/*Openj9*.*")
    }

    val shadowTask = project(":javaagent").tasks.named<Jar>("shadowJar")
    val agentJarPath = shadowTask.flatMap { it.archiveFile }
    inputs.files(agentJarPath)
      .withPropertyName("javaagent")
      .withNormalizer(ClasspathNormalizer::class)

    val extensionTask = project(":smoke-tests:extensions:test-extension").tasks.named<Jar>("jar")
    val extensionJarPath = extensionTask.flatMap { it.archiveFile }

    val extensionTestAppTask = project(":smoke-tests:extensions:test-app").tasks.named<Jar>("jar")
    val extensionTestAppJarPath = extensionTestAppTask.flatMap { it.archiveFile }

    val legacySpringBootTask = project(":smoke-tests:images:spring-boot-1.3").tasks.named<Jar>("jar")
    val legacySpringBootJarPath = legacySpringBootTask.flatMap { it.archiveFile }
    inputs.files(extensionJarPath).withPropertyName("smokeTestExtension")
    inputs.files(extensionTestAppJarPath)
      .withPropertyName("smokeTestExtensionApp")
      .withNormalizer(ClasspathNormalizer::class)
    inputs.files(legacySpringBootJarPath)
      .withPropertyName("legacySpringBootLogCorrelationFixture")
      .withNormalizer(ClasspathNormalizer::class)

    dependsOn(shadowTask, extensionTestAppTask, extensionTask, legacySpringBootTask)

    doFirst {
      jvmArgs(
        "-Dio.opentelemetry.smoketest.agent.shadowJar.path=${agentJarPath.get()}",
        "-Dio.opentelemetry.smoketest.extension.path=${extensionJarPath.get()}",
        "-Dio.opentelemetry.smoketest.extension.testapp.path=${extensionTestAppJarPath.get()}",
        "-Dio.opentelemetry.smoketest.springboot13.path=${legacySpringBootJarPath.get()}"
      )
    }
  }

  register<Test>("testLimitedMatrix") {
    description = "Runs the limited app-server matrix shared by PRs and main."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
  }
  register<Test>("testAdditionalVariants") {
    description = "Runs app-server cases outside the limited matrix."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
  }

  if (System.getProperty("os.name").lowercase().contains("windows")) {
    named<Test>("testAdditionalVariants") {
      // Concurrent container startup and cleanup can hang in Windows Host Network Service.
      mustRunAfter(named("testLimitedMatrix"))
    }
  }
}
