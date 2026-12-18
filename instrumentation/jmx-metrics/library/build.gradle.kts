import io.opentelemetry.instrumentation.gradle.executions
import java.time.Duration

plugins {
  id("otel.library-instrumentation")
  id("otel.testcontainers-testing")
}

val baseAgent = configurations.create("baseAgent") {
  isCanBeConsumed = false
  isCanBeResolved = true
}

val jmxAgent = configurations.create("jmxAgent") {
  isCanBeConsumed = false
  isCanBeResolved = true
}

val testWebApp = configurations.create("testWebApp") {
  isCanBeConsumed = false
  isCanBeResolved = true
}

val camelTestApp = configurations.create("camelTestApp") {
  isCanBeConsumed = false
  isCanBeResolved = true
}

val weblogicTestApp = configurations.create("weblogicTestApp") {
  isCanBeConsumed = false
  isCanBeResolved = true
}

dependencies {
  implementation("org.snakeyaml:snakeyaml-engine")

  baseAgent(project(":javaagent", configuration = "baseJar"))
  jmxAgent(project(":instrumentation:jmx-metrics:javaagent", configuration = "shadow"))
  testWebApp(project(":instrumentation:jmx-metrics:test-apps:test-webapp", configuration = "testWebApp"))
  camelTestApp(project(":instrumentation:jmx-metrics:test-apps:test-camel-app", configuration = "camelTestApp"))
  weblogicTestApp(project(":instrumentation:jmx-metrics:test-apps:test-weblogic-app", configuration = "weblogicTestApp"))

  testImplementation("io.opentelemetry.javaagent:opentelemetry-testing-common")
  testImplementation("org.testcontainers:testcontainers")

  testImplementation("org.testcontainers:testcontainers-junit-jupiter")
  testImplementation("com.linecorp.armeria:armeria-junit5:1.31.3")
  testImplementation("com.linecorp.armeria:armeria-grpc:1.31.3")
  testImplementation("io.opentelemetry.proto:opentelemetry-proto:1.5.0-alpha")
  testImplementation("io.github.netmikey.logunit:logunit-jul")

  testImplementation(platform("io.grpc:grpc-bom:1.82.1"))
  testImplementation("io.grpc:grpc-netty-shaded")
}

tasks {
  check {
    dependsOn(testing.suites)
  }
}

val containerTestPackage =
  "io.opentelemetry.instrumentation.jmx.rules.containers"

val containerTestClasses = fileTree("src/test/java") {
  include("${containerTestPackage.replace('.', '/')}/*Test.java")
}.files
  .map { "$containerTestPackage.${it.nameWithoutExtension}" }
  .sorted()

require(containerTestClasses.isNotEmpty()) {
  "No JMX container test classes found"
}

testing.suites {
  executions("test") {
    configureEach {
      val registryDir = layout.projectDirectory.dir("../model").asFile.absolutePath
      inputs.dir(registryDir).withPathSensitivity(PathSensitivity.RELATIVE)

      jvmArgumentProviders += CommandLineArgumentProvider {
        listOf("-Dio.opentelemetry.registry.path=$registryDir")
      }
    }

    configureDefault {
      filter {
        containerTestClasses.forEach { excludeTestsMatching(it) }
      }
    }

    containerTestClasses.forEach { testClass ->
      register(testClass.substringAfterLast('.').removeSuffix("Test")) {
        filter.includeTestsMatching(testClass)

        // the base agent only contains the agent machinery and the internal instrumentations that it
        // requires, the JMX instrumentation is added on top of it. Using the full agent would capture
        // telemetry from the target systems that is unrelated to JMX metrics.
        inputs.files(baseAgent)
          .withPropertyName("javaagent")
          .withNormalizer(ClasspathNormalizer::class)
        inputs.files(jmxAgent)
          .withPropertyName("jmxInstrumentation")
          .withNormalizer(ClasspathNormalizer::class)
        inputs.files(testWebApp)
          .withPropertyName("testWebApp")
          .withNormalizer(ClasspathNormalizer::class)

        val agentJarPath = baseAgent.elements.map { it.single().asFile.absolutePath }
        val jmxInstrumentationJarPath = jmxAgent.elements.map { it.single().asFile.absolutePath }
        val testAppWarPath = testWebApp.elements.map { it.single().asFile.absolutePath }
        jvmArgumentProviders += CommandLineArgumentProvider {
          listOf(
            "-Dio.opentelemetry.javaagent.path=${agentJarPath.get()}",
            "-Dio.opentelemetry.javaagent.jmx.path=${jmxInstrumentationJarPath.get()}",
            "-Dio.opentelemetry.testapp.path=${testAppWarPath.get()}",
          )
        }

        when (testClass.substringAfterLast('.')) {
          "CamelTest" -> {
            inputs.files(camelTestApp)
              .withPropertyName("camelTestApp")
              .withNormalizer(ClasspathNormalizer::class)
            val camelTestAppJarPath = camelTestApp.elements.map { it.single().asFile.absolutePath }
            jvmArgumentProviders += CommandLineArgumentProvider {
              listOf("-Dio.opentelemetry.cameltestapp.path=${camelTestAppJarPath.get()}")
            }
          }

          "WeblogicTest" -> {
            inputs.files(weblogicTestApp)
              .withPropertyName("weblogicTestApp")
              .withNormalizer(ClasspathNormalizer::class)
            val weblogicTestAppJarPath = weblogicTestApp.elements.map { it.single().asFile.absolutePath }
            val weblogicEnabled =
              providers.systemProperty("io.opentelemetry.jmx.weblogic.enabled").orElse("false")
            inputs.property("weblogicEnabled", weblogicEnabled)
            jvmArgumentProviders += CommandLineArgumentProvider {
              listOf(
                "-Dio.opentelemetry.weblogictestapp.path=${weblogicTestAppJarPath.get()}",
                "-Dio.opentelemetry.jmx.weblogic.enabled=${weblogicEnabled.get()}",
              )
            }
          }
        }
      }
    }
  }
}
