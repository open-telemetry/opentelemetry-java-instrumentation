import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.nullaway-conventions")
}

muzzle {
  pass {
    group.set("org.springframework")
    module.set("spring-context")
    versions.set("[4.0.0.RELEASE,6)")
    assertInverse.set(true)
  }
}

dependencies {
  bootstrap(project(":instrumentation:rmi:bootstrap"))
  testInstrumentation(project(":instrumentation:rmi:javaagent"))

  library("org.springframework:spring-context:4.0.0.RELEASE")
  library("org.springframework:spring-aop:4.0.0.RELEASE")
  testLibrary("org.springframework.boot:spring-boot:1.1.0.RELEASE")
  testImplementation("org.apache.tomee:openejb-core:8.0.16")

  // rmi remoting was removed in spring 6
  latestDepTestLibrary("org.springframework:spring-context:5.+") // documented limitation
  latestDepTestLibrary("org.springframework:spring-aop:5.+") // documented limitation
  latestDepTestLibrary("org.springframework.boot:spring-boot:2.+") // documented limitation
}

testing.suites {
  unitTests()

  executions("test") {
    configureEach {
      // OpenEJB calls Policy.setPolicy, which newer JDKs no longer support.
      val maxTestJavaVersion = JavaVersion.VERSION_23
      val testJavaVersion = otelProps.testJavaVersion
      if (testJavaVersion != null) {
        enabled = enabled && testJavaVersion <= maxTestJavaVersion
      } else {
        javaLauncher.set(project.javaToolchains.launcherFor {
          languageVersion.set(JavaLanguageVersion.of(maxTestJavaVersion.majorVersion))
        })
      }
      jvmArgs("-Djava.rmi.server.hostname=127.0.0.1")
    }
  }
}

configurations.testRuntimeClasspath {
  resolutionStrategy {
    // requires old logback (and therefore also old slf4j)
    force("ch.qos.logback:logback-classic:1.2.11")
    force("org.slf4j:slf4j-api:1.7.36")
  }
}
