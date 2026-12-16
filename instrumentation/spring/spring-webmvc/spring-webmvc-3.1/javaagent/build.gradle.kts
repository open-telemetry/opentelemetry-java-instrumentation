import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.nullaway-conventions")
}

muzzle {
  pass {
    group.set("org.springframework")
    module.set("spring-webmvc")
    versions.set("[3.1.0.RELEASE,6)")
    // 3.2.1.RELEASE has transitive dependencies like spring-web as "provided" instead of "compile"
    skip("3.2.1.RELEASE")
    extraDependency("javax.servlet:javax.servlet-api:3.0.1")
    assertInverse.set(true)
  }
}

dependencies {
  bootstrap(project(":instrumentation:servlet:servlet-common:bootstrap"))

  implementation(project(":instrumentation:spring:spring-webmvc:spring-webmvc-common-3.1:javaagent"))

  library("org.springframework:spring-webmvc:3.1.0.RELEASE")
  compileOnly("javax.servlet:javax.servlet-api:3.1.0")

  // Include servlet instrumentation for verifying the tomcat requests
  testInstrumentation(project(":instrumentation:spring:spring-webmvc:spring-webmvc-6.0:javaagent"))
  testInstrumentation(project(":instrumentation:servlet:servlet-3.0:javaagent"))
  testInstrumentation(project(":instrumentation:tomcat:tomcat-7.0:javaagent"))

  testImplementation("org.apache.tomcat.embed:tomcat-embed-core:9.0.125")

  latestDepTestLibrary("org.springframework:spring-webmvc:3.1.0.RELEASE") // see test suite below
}

testing.suites {
  register<JvmTestSuite>("springBootTest") {
    dependencies {
      implementation(project(":instrumentation:spring:spring-webmvc:spring-webmvc-common-3.1:testing"))

      val bootVersion = baseVersion("1.5.17.RELEASE").orLatest("2.+") // see spring-webmvc-6.0 module
      implementation("org.springframework.boot:spring-boot-starter-test:$bootVersion")
      implementation("org.springframework.boot:spring-boot-starter-web:$bootVersion")
      implementation("org.springframework.boot:spring-boot-starter-security:$bootVersion")
    }

    configurations.named(sources.runtimeClasspathConfigurationName) {
      resolutionStrategy {
        // Requires old logback (and therefore also old slf4j).
        force("ch.qos.logback:logback-classic:1.2.11")
        force("org.slf4j:slf4j-api:1.7.36")
      }
    }
  }

  executions("test") {
    configureEach {
      telemetryConfig("otel.instrumentation.common.controller-telemetry.enabled", "true")
    }
  }

  executions("springBootTest") {
    configureEach {
      systemProperty("testLatestDeps", otelProps.testLatestDeps)

      // required on jdk17
      jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
      jvmArgs("-XX:+IgnoreUnrecognizedVMOptions")

      telemetryConfig("otel.instrumentation.common.controller-telemetry.enabled", "true")
      telemetryConfig("otel.instrumentation.common.view-telemetry.enabled", "true")
    }
    register("Experimental") {
      telemetryConfig("otel.instrumentation.spring-webmvc.experimental-span-attributes", "true")
    }
  }
}

tasks.check {
  dependsOn(testing.suites)
}
