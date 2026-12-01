plugins {
  id("otel.java-conventions")
  alias(springBoot32.plugins.versions)
  id("otel.spring-native-test-conventions")
}

description = "smoke-tests-otel-starter-spring-boot-3.2"

otelJava {
  minJavaVersionSupported.set(JavaVersion.VERSION_17)
}

dependencies {
  implementation("org.springframework.boot:spring-boot-starter-web")
  implementation("org.springframework.boot:spring-boot-starter-data-jdbc")
  runtimeOnly("com.h2database:h2")
  implementation("org.apache.commons:commons-dbcp2")
  implementation("org.springframework.kafka:spring-kafka")
  implementation("org.springframework.boot:spring-boot-starter-data-mongodb")
  implementation("org.springframework.boot:spring-boot-starter-aop")
  implementation(platform(org.springframework.boot.gradle.plugin.SpringBootPlugin.BOM_COORDINATES))

  implementation(project(":smoke-tests-otel-starter:spring-boot-common"))
  testImplementation("org.springframework.boot:spring-boot-starter-test")

  if (otelProps.testLatestDeps) {
    // with spring boot 3.5.0 versions of org.mongodb:mongodb-driver-sync and org.mongodb:mongodb-driver-core
    // are not in sync
    testImplementation("org.mongodb:mongodb-driver-sync:latest.release")
  }
}

testing.suites {
  register<JvmTestSuite>("testDeclarativeConfig") {
    dependencies {
      implementation(project())
      implementation(project(":smoke-tests-otel-starter:spring-boot-common"))
      implementation(platform(org.springframework.boot.gradle.plugin.SpringBootPlugin.BOM_COORDINATES))
      implementation("org.springframework.boot:spring-boot-starter-web")
      implementation("org.springframework.boot:spring-boot-starter-test")

      if (otelProps.testLatestDeps) {
        implementation("org.mongodb:mongodb-driver-sync:latest.release")
      }
    }
  }
}

plugins.withId("org.graalvm.buildtools.native") {
  // Spring AOT processes the main application and the built-in test source set.
  sourceSets.main {
    resources.srcDir("src/testDeclarativeConfig/resources")
  }
  sourceSets.test {
    java.srcDir("src/testDeclarativeConfig/java")
    resources.srcDir("src/testDeclarativeConfig/resources")
  }
}

springBoot {
  mainClass = "io.opentelemetry.spring.smoketest.OtelSpringStarterSmokeTestApplication"
}

tasks {
  check {
    dependsOn(testing.suites)
  }

  bootJar {
    enabled = false
  }
}
