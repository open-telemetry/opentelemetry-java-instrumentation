import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.library-instrumentation")
  id("otel.nullaway-conventions")
}

base.archivesName.set("opentelemetry-spring-boot-autoconfigure")
group = "io.opentelemetry.instrumentation"

val springBootVersion =
  "2.7.18" // AutoConfiguration is added in 2.7.0, but can be used with older versions

// r2dbc-proxy is shadowed to prevent org.springframework.boot.autoconfigure.r2dbc.R2dbcAutoConfiguration
// from being loaded by Spring Boot (by the presence of META-INF/services/io.r2dbc.spi.ConnectionFactoryProvider) - even if the user doesn't want to use R2DBC.
sourceSets {
  main {
    val shadedDep = project(":instrumentation:r2dbc-1.0:library-instrumentation-shaded")
    output.dir(
      shadedDep.file("build/extracted/shadow-spring"),
      "builtBy" to ":instrumentation:r2dbc-1.0:library-instrumentation-shaded:extractShadowJarSpring",
    )
  }
  create("javaSpring3") {
    java {
      setSrcDirs(listOf("src/main/javaSpring3"))
    }
  }
  create("javaSpring4") {
    java {
      setSrcDirs(listOf("src/main/javaSpring4"))
    }
  }
}

configurations {
  // the javaSpring3 and javaSpring4 source sets are bundled into the main jar, so they need to see
  // the same dependencies as the main source set
  named("javaSpring3CompileOnly") {
    extendsFrom(configurations["compileOnly"], configurations["implementation"])
  }
  named("javaSpring4CompileOnly") {
    extendsFrom(configurations["compileOnly"], configurations["implementation"])
  }
}

dependencies {
  compileOnly("org.springframework.boot:spring-boot-autoconfigure:$springBootVersion")
  annotationProcessor("org.springframework.boot:spring-boot-autoconfigure-processor:$springBootVersion")
  annotationProcessor("org.springframework.boot:spring-boot-configuration-processor:$springBootVersion")
  implementation("javax.validation:validation-api")
  compileOnly("org.springframework.kafka:spring-kafka:2.9.0")

  implementation(project(":instrumentation-annotations-support"))
  implementation(project(":instrumentation:kafka:kafka-clients:kafka-clients-2.6:library"))
  implementation(project(":instrumentation:mongo:mongo-3.1:library"))
  compileOnly(
    project(
      path = ":instrumentation:r2dbc-1.0:library-instrumentation-shaded",
      configuration = "shadow"
    )
  )
  implementation(
    project(
      ":instrumentation:spring:spring-cloud-gateway:spring-cloud-gateway-3.0:library"
    )
  )
  implementation(project(":instrumentation:spring:spring-kafka-2.7:library"))
  implementation(project(":instrumentation:spring:spring-web:spring-web-3.1:library"))
  implementation(project(":instrumentation:spring:spring-webmvc:spring-webmvc-5.3:library"))
  compileOnly("javax.servlet:javax.servlet-api:3.1.0")
  implementation(project(":instrumentation:spring:spring-webflux:spring-webflux-5.3:library"))
  implementation(project(":instrumentation:micrometer:micrometer-1.5:library"))
  implementation(project(":instrumentation:log4j:log4j-appender-2.17:library"))
  compileOnly("org.apache.logging.log4j:log4j-core:2.17.0")
  implementation(project(":instrumentation:logback:logback-appender-1.0:library"))
  implementation(project(":instrumentation:logback:logback-mdc-1.0:library"))
  compileOnly("ch.qos.logback:logback-classic:1.0.0")
  implementation(project(":instrumentation:jdbc:library"))
  implementation(project(":instrumentation:runtime-telemetry:library"))

  library("org.springframework.boot:spring-boot-starter-actuator:$springBootVersion")
  library("org.springframework.boot:spring-boot-starter-aop:$springBootVersion")
  library("org.springframework.boot:spring-boot-starter-web:$springBootVersion")
  library("org.springframework.boot:spring-boot-starter-webflux:$springBootVersion")
  library("org.springframework.boot:spring-boot-starter-data-mongodb:$springBootVersion")
  library("org.springframework.boot:spring-boot-starter-data-r2dbc:$springBootVersion")
  library("org.springframework.boot:spring-boot-starter-data-jdbc:$springBootVersion")

  // TODO: Remove in 3.0.0; retained for compatibility with the 2.x Spring artifacts.
  api("io.opentelemetry.semconv:opentelemetry-semconv")
  implementation("io.opentelemetry:opentelemetry-sdk-extension-autoconfigure")
  implementation("io.opentelemetry:opentelemetry-sdk-extension-declarative-config")
  implementation(project(":sdk-autoconfigure-support"))
  implementation(project(":declarative-config-bridge"))
  compileOnly("io.opentelemetry:opentelemetry-extension-trace-propagators")
  compileOnly("io.opentelemetry.contrib:opentelemetry-aws-xray-propagator")
  compileOnly("io.opentelemetry:opentelemetry-exporter-logging")
  compileOnly("io.opentelemetry:opentelemetry-exporter-otlp")
  compileOnly(project(":instrumentation-annotations"))

  compileOnly(project(":instrumentation:resources:library"))
  annotationProcessor("com.google.auto.service:auto-service")
  compileOnly("com.google.auto.service:auto-service-annotations")

  testLibrary("org.springframework.boot:spring-boot-starter-test:$springBootVersion") {
    exclude("org.junit.vintage", "junit-vintage-engine")
  }
  testLibrary("org.springframework.cloud:spring-cloud-starter-gateway:3.1.8")

  testImplementation("javax.servlet:javax.servlet-api:3.1.0")
  testImplementation("jakarta.servlet:jakarta.servlet-api:5.0.0")
  testRuntimeOnly("com.h2database:h2:1.4.197")
  testRuntimeOnly("io.r2dbc:r2dbc-h2:1.0.0.RELEASE")

  testImplementation("io.opentelemetry:opentelemetry-sdk")
  testImplementation("io.opentelemetry:opentelemetry-sdk-testing")
  testImplementation("io.opentelemetry:opentelemetry-api-incubator")
  testImplementation(project(":instrumentation:resources:library"))
  testImplementation("io.opentelemetry:opentelemetry-sdk-extension-autoconfigure-spi")
  testImplementation("io.opentelemetry:opentelemetry-extension-trace-propagators")
  testImplementation("io.opentelemetry.contrib:opentelemetry-aws-xray-propagator")
  testImplementation("io.opentelemetry:opentelemetry-exporter-logging")
  testImplementation("io.opentelemetry:opentelemetry-exporter-otlp")
  testImplementation(project(":instrumentation-annotations"))
  testImplementation(project(":instrumentation:spring:spring-boot-autoconfigure:testing"))

  latestDepTestLibrary("org.springframework.boot:spring-boot-starter-micrometer-metrics:latest.release")

  // needed for the Spring Boot 3 support
  implementation(project(":instrumentation:spring:spring-webmvc:spring-webmvc-6.0:library"))

  // give access to common classes
  add("javaSpring3CompileOnly", files(sourceSets.main.get().output.classesDirs))
  add("javaSpring3CompileOnly", "org.springframework.boot:spring-boot-starter-web:3.2.4")
  add("javaSpring3CompileOnly", "io.opentelemetry:opentelemetry-sdk-extension-autoconfigure")
  add(
    "javaSpring3CompileOnly",
    project(":instrumentation:spring:spring-web:spring-web-3.1:library")
  )
  add(
    "javaSpring3CompileOnly",
    project(":instrumentation:spring:spring-webmvc:spring-webmvc-6.0:library")
  )

  // Spring Boot 4
  add("javaSpring4CompileOnly", files(sourceSets.main.get().output.classesDirs))
  add("javaSpring4CompileOnly", "org.springframework.boot:spring-boot-starter-kafka:4.0.0")
  add("javaSpring4CompileOnly", "org.springframework.boot:spring-boot-autoconfigure:4.0.0")
  add("javaSpring4CompileOnly", "org.springframework.boot:spring-boot-jdbc:4.0.0")
  add("javaSpring4CompileOnly", "org.springframework.boot:spring-boot-starter-jdbc:4.0.0")
  add("javaSpring4CompileOnly", "org.springframework.boot:spring-boot-restclient:4.0.0")
  add("javaSpring4CompileOnly", "org.springframework.boot:spring-boot-webclient:4.0.0")
  add("javaSpring4CompileOnly", "org.springframework.boot:spring-boot-starter-data-mongodb:4.0.0")
  add(
    "javaSpring4CompileOnly",
    "org.springframework.boot:spring-boot-starter-micrometer-metrics:4.0.0"
  )
  add(
    "javaSpring4CompileOnly",
    project(":instrumentation:kafka:kafka-clients:kafka-clients-2.6:library")
  )
  add("javaSpring4CompileOnly", project(":instrumentation:spring:spring-kafka-2.7:library"))
  add("javaSpring4CompileOnly", project(":instrumentation:mongo:mongo-3.1:library"))
  add("javaSpring4CompileOnly", project(":instrumentation:micrometer:micrometer-1.5:library"))
  add(
    "javaSpring4CompileOnly",
    project(":instrumentation:spring:spring-web:spring-web-3.1:library")
  )
  add("javaSpring4CompileOnly", project(":instrumentation:spring:spring-webflux:spring-webflux-5.3:library"))
}

// spring 6 (spring boot 3) requires java 17
if (otelProps.testLatestDeps) {
  otelJava {
    minJavaVersionSupported.set(JavaVersion.VERSION_17)
  }
}

val testJavaVersion = otelProps.testJavaVersion
val testSpring3 =
  (testJavaVersion == null || testJavaVersion.compareTo(JavaVersion.VERSION_17) >= 0)

testing.suites {
  register<JvmTestSuite>("testLog4jAppender") {
    dependencies {
      implementation(project())
      implementation("io.opentelemetry:opentelemetry-sdk")
      implementation("io.opentelemetry:opentelemetry-sdk-testing")
      implementation("org.springframework.boot:spring-boot-autoconfigure:$springBootVersion")

      implementation(project(":instrumentation:log4j:log4j-appender-2.17:library"))
      implementation("org.apache.logging.log4j:log4j-core:2.17.0")
    }
  }

  register<JvmTestSuite>("testLogbackAppender") {
    dependencies {
      implementation(project())
      implementation("io.opentelemetry:opentelemetry-sdk")
      implementation("io.opentelemetry:opentelemetry-sdk-testing")
      implementation("org.springframework.boot:spring-boot-autoconfigure:$springBootVersion")

      implementation(project(":instrumentation:logback:logback-appender-1.0:library"))
      implementation(project(":instrumentation:logback:logback-mdc-1.0:library"))
      implementation("net.logstash.logback:logstash-logback-encoder:6.6")
      // using the same versions as in the spring-boot-autoconfigure
      implementation("ch.qos.logback:logback-classic") {
        version {
          strictly("1.2.11")
        }
      }
      implementation("org.slf4j:slf4j-api") {
        version {
          strictly("1.7.32")
        }
      }
    }
  }

  register<JvmTestSuite>("testLogbackMissing") {
    dependencies {
      implementation(project())
      implementation("org.springframework.boot:spring-boot-autoconfigure:$springBootVersion")

      implementation("org.slf4j:slf4j-api") {
        version {
          strictly("1.7.32")
        }
      }
    }
  }

  register<JvmTestSuite>("testSpring2") {
    dependencies {
      implementation(project())
      implementation("io.opentelemetry:opentelemetry-sdk")
      implementation("io.opentelemetry:opentelemetry-sdk-testing")
      implementation("io.opentelemetry:opentelemetry-sdk-extension-autoconfigure")
      implementation(project(":instrumentation-api"))
      implementation(project(":instrumentation:micrometer:micrometer-1.5:library"))
      implementation(project(":instrumentation:spring:spring-boot-autoconfigure:testing"))
      // configure Spring Boot 3.x dependencies for latest dep testing
      val version = baseVersion(springBootVersion).orLatest("3.+")
      implementation("org.springframework.boot:spring-boot-starter-test:$version")
      implementation("org.springframework.boot:spring-boot-starter-actuator:$version")
      implementation("org.springframework.boot:spring-boot-starter-web:$version")
      implementation("org.springframework.boot:spring-boot-starter-webflux:$version")
      implementation("org.springframework.boot:spring-boot-starter-jdbc:$version")
      implementation("org.springframework.boot:spring-boot-starter-data-r2dbc:$version")
      val springKafkaVersion = baseVersion("2.9.0").orLatest("3.+")
      implementation("org.springframework.kafka:spring-kafka:$springKafkaVersion")
      implementation("javax.servlet:javax.servlet-api:3.1.0")
      runtimeOnly("io.lettuce:lettuce-core:6.1.10.RELEASE")
      runtimeOnly("com.h2database:h2:1.4.197")
      runtimeOnly("io.r2dbc:r2dbc-h2:1.0.0.RELEASE")
    }
    project.tasks.named<JavaCompile>(sources.compileJavaTaskName) {
      sourceCompatibility = "17"
      targetCompatibility = "17"
      options.release.set(17)
    }
  }

  register<JvmTestSuite>("testSpring3") {
    dependencies {
      implementation(project())
      val version = baseVersion("3.2.4").orLatest("3.+")
      implementation("org.springframework.boot:spring-boot-starter-web:$version")
      implementation("io.opentelemetry:opentelemetry-sdk-extension-autoconfigure")
      implementation(project(":instrumentation:spring:spring-web:spring-web-3.1:library"))
      implementation(project(":instrumentation:spring:spring-webmvc:spring-webmvc-6.0:library"))
      implementation("jakarta.servlet:jakarta.servlet-api:5.0.0")
      implementation("org.springframework.boot:spring-boot-starter-test:$version")
      implementation(project(":instrumentation:spring:spring-boot-autoconfigure:testing"))
    }
    project.tasks.named<JavaCompile>(sources.compileJavaTaskName) {
      sourceCompatibility = "17"
      targetCompatibility = "17"
      options.release.set(17)
    }
  }

  register<JvmTestSuite>("testSpring4") {
    dependencies {
      implementation(project())
      implementation("io.opentelemetry:opentelemetry-sdk-extension-autoconfigure")
      val version = baseVersion("4.0.0").orLatest()
      implementation("org.springframework.boot:spring-boot-starter-jdbc:$version")
      implementation("org.springframework.boot:spring-boot-restclient:$version")
      implementation("org.springframework.boot:spring-boot-webclient:$version")
      implementation("org.springframework.boot:spring-boot-starter-kafka:$version")
      implementation("org.springframework.boot:spring-boot-starter-actuator:$version")
      implementation("org.springframework.boot:spring-boot-starter-data-r2dbc:$version")
      implementation("org.springframework.boot:spring-boot-starter-micrometer-metrics:$version")
      implementation("io.opentelemetry:opentelemetry-sdk")
      implementation("io.opentelemetry:opentelemetry-sdk-testing")
      implementation(project(":instrumentation-api"))
      implementation(project(":instrumentation:micrometer:micrometer-1.5:library"))
      implementation(project(":instrumentation:spring:spring-boot-autoconfigure:testing"))
      implementation("org.springframework.boot:spring-boot-starter-test:$version")
      runtimeOnly("com.h2database:h2:1.4.197")
      runtimeOnly("io.r2dbc:r2dbc-h2:1.0.0.RELEASE")
    }
    project.tasks.named<JavaCompile>(sources.compileJavaTaskName) {
      sourceCompatibility = "17"
      targetCompatibility = "17"
      options.release.set(17)
    }
  }

  register<JvmTestSuite>("testDeclarativeConfig") {
    dependencies {
      implementation(project())
      implementation("io.opentelemetry:opentelemetry-sdk")
      implementation("io.opentelemetry:opentelemetry-sdk-testing")
      implementation("io.opentelemetry:opentelemetry-exporter-logging")
      implementation("io.opentelemetry:opentelemetry-exporter-otlp")
      implementation("io.opentelemetry:opentelemetry-sdk-extension-autoconfigure-spi")
      implementation("io.opentelemetry:opentelemetry-sdk-extension-declarative-config")
      implementation("org.springframework.boot:spring-boot-starter-test:$springBootVersion") {
        exclude("org.junit.vintage", "junit-vintage-engine")
      }
      implementation("org.springframework.boot:spring-boot-starter-web:$springBootVersion")
      implementation(project(":instrumentation:logback:logback-appender-1.0:library"))
      implementation(project(":instrumentation:logback:logback-mdc-1.0:library"))
      implementation("ch.qos.logback:logback-classic") {
        version {
          strictly("1.2.11")
        }
      }
      implementation("org.slf4j:slf4j-api") {
        version {
          strictly("1.7.32")
        }
      }
    }
  }

  register<JvmTestSuite>("testDeclarativeConfigSpring3") {
    sources {
      java {
        setSrcDirs(listOf("src/testDeclarativeConfig/java"))
        include("**/DeclarativeSpanLoggingDiscoveryTest.java")
      }
      resources.setSrcDirs(listOf("src/testDeclarativeConfig/resources"))
    }
    dependencies {
      implementation(project())
      implementation("io.opentelemetry:opentelemetry-exporter-logging")
      implementation("io.opentelemetry:opentelemetry-exporter-otlp")
      implementation("io.opentelemetry:opentelemetry-sdk-extension-declarative-config")
      val version = baseVersion("3.2.4").orLatest("3.+")
      implementation("org.springframework.boot:spring-boot-starter-web:$version")
      implementation("org.springframework.boot:spring-boot-starter-test:$version")
    }
    project.tasks.named<JavaCompile>(sources.compileJavaTaskName) {
      sourceCompatibility = "17"
      targetCompatibility = "17"
      options.release.set(17)
    }
  }

  executions("testSpring2", "testSpring3", "testSpring4", "testDeclarativeConfigSpring3") {
    configureEach {
      enabled = testSpring3
    }
  }
}

configurations.configureEach {
  if (name.contains("testLogbackMissing")) {
    exclude("ch.qos.logback", "logback-classic")
  }
}

tasks {
  withType<Test>().configureEach {
    systemProperty("testLatestDeps", otelProps.testLatestDeps)

    // required on jdk17
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
    // for @SetEnvironmentVariable
    jvmArgs("--add-opens=java.base/java.util=ALL-UNNAMED")
    jvmArgs("-XX:+IgnoreUnrecognizedVMOptions")
  }

  named<JavaCompile>("compileJavaSpring3Java") {
    sourceCompatibility = "17"
    targetCompatibility = "17"
    options.release.set(17)
  }

  named<JavaCompile>("compileJavaSpring4Java") {
    sourceCompatibility = "17"
    targetCompatibility = "17"
    options.release.set(17)
  }

  named<Jar>("jar") {
    from(sourceSets["javaSpring3"].output)
    from(sourceSets["javaSpring4"].output)
  }

  named<Jar>("sourcesJar") {
    from(sourceSets["javaSpring3"].java)
    from(sourceSets["javaSpring4"].java)
  }

  check {
    dependsOn(testing.suites)
  }
}

configurations.named("testLog4jAppenderRuntimeClasspath") {
  exclude(group = "ch.qos.logback")
}
