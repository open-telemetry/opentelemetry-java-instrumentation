import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.telemetryConfig
import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.testcontainers-testing")
}

val camelversion = "2.20.1" // first version that the tests pass on
val camelRabbitmqVersion = "2.25.1"

muzzle {
  pass {
    group.set("org.apache.camel")
    module.set("camel-core")
    versions.set("[2.19,3)")
    assertInverse.set(true)
    extraDependency("javax.jms:jms-api:1.1-rev-1")
    extraDependency("org.apache.kafka:kafka-clients:0.11.0.0")
    extraDependency("org.apache.camel:camel-aws")
    extraDependency("org.apache.camel:camel-kafka")
    extraDependency("org.apache.camel:camel-rabbitmq")
    excludeInstrumentationName("kafka-clients")
    excludeInstrumentationName("kafka-clients-metrics")
  }
}

description = "camel-2-20"

dependencies {
  compileOnly("org.apache.camel:camel-core:$camelversion")
  compileOnly("org.apache.camel:camel-aws:$camelversion")
  compileOnly("org.apache.camel:camel-rabbitmq:$camelRabbitmqVersion") {
    exclude(group = "org.apache.camel", module = "camel-core")
  }
  compileOnly("javax.jms:jms-api:1.1-rev-1")
  compileOnly("org.apache.kafka:kafka-clients:0.11.0.0")
  implementation("io.opentelemetry.contrib:opentelemetry-aws-xray-propagator")
  implementation(project(":instrumentation:aws-sdk:aws-sdk-1.11:library"))
  implementation(project(":instrumentation:kafka:kafka-clients:kafka-clients-0.11:javaagent"))

  bootstrap(project(":instrumentation:kafka:kafka-clients:kafka-clients-0.11:bootstrap"))
  testImplementation(project(":instrumentation:kafka:kafka-clients:kafka-clients-0.11:bootstrap"))
  bootstrap(project(":instrumentation:jms:jms-common-1.1:bootstrap"))

  // without adding this dependency, javadoc fails:
  //   warning: unknown enum constant XmlAccessType.PROPERTY
  //   reason: class file for javax.xml.bind.annotation.XmlAccessType not found
  // due to usage of org.apache.camel.model.RouteDefinition in CamelTracingService
  // which has jaxb class-level annotations
  compileOnly("javax.xml.bind:jaxb-api:2.3.1")

  compileOnly("com.google.auto.value:auto-value-annotations")
  annotationProcessor("com.google.auto.value:auto-value")

  testInstrumentation(project(":instrumentation:apache-httpclient:apache-httpclient-2.0:javaagent"))
  testInstrumentation(project(":instrumentation:servlet:servlet-3.0:javaagent"))
  testInstrumentation(project(":instrumentation:aws-sdk:aws-sdk-1.11:javaagent"))
  testInstrumentation(project(":instrumentation:jms:jms-1.1:javaagent"))
  testInstrumentation(project(":instrumentation:kafka:kafka-clients:kafka-clients-0.11:javaagent"))
  testInstrumentation(project(":instrumentation:rabbitmq-2.7:javaagent"))

  testInstrumentation(project(":instrumentation:cassandra:cassandra-3.0:javaagent"))

  testImplementation("org.apache.camel:camel-core:$camelversion")
  testImplementation("org.apache.camel:camel-spring-boot-starter:$camelversion")
  testImplementation("org.apache.camel:camel-jetty-starter:$camelversion")
  testImplementation("org.apache.camel:camel-http-starter:$camelversion")
  testImplementation("org.apache.camel:camel-jaxb-starter:$camelversion")
  testImplementation("org.apache.camel:camel-undertow:$camelversion")
  testImplementation("org.apache.camel:camel-aws:$camelversion")
  testImplementation("org.apache.camel:camel-cassandraql:$camelversion")
  testImplementation("org.apache.camel:camel-jms:$camelversion")
  testImplementation("org.apache.camel:camel-kafka:$camelversion")
  testImplementation("org.apache.camel:camel-rabbitmq:$camelRabbitmqVersion") {
    exclude(group = "org.apache.camel", module = "camel-core")
  }
  testImplementation("org.apache.camel:camel-sjms:$camelversion")
  testImplementation("org.apache.activemq:activemq-broker:5.16.5")

  testImplementation("org.springframework.boot:spring-boot-starter-test:1.5.17.RELEASE")
  testImplementation("org.springframework.boot:spring-boot-starter:1.5.17.RELEASE")

  testImplementation("javax.xml.bind:jaxb-api:2.3.1")
  testImplementation("org.elasticmq:elasticmq-rest-sqs_2.13")

  testImplementation("org.testcontainers:testcontainers-cassandra")
  testImplementation("org.testcontainers:testcontainers-kafka")
  testImplementation("org.testcontainers:testcontainers-junit-jupiter")
  testImplementation("com.datastax.oss:java-driver-core:4.16.0") {
    exclude(group = "io.dropwizard.metrics", module = "metrics-core")
  }

  latestDepTestLibrary("org.apache.camel:camel-core:2.+") // documented limitation
  latestDepTestLibrary("org.apache.camel:camel-spring-boot-starter:2.+") // documented limitation
  latestDepTestLibrary("org.apache.camel:camel-jetty-starter:2.+") // documented limitation
  latestDepTestLibrary("org.apache.camel:camel-http-starter:2.+") // documented limitation
  latestDepTestLibrary("org.apache.camel:camel-jaxb-starter:2.+") // documented limitation
  latestDepTestLibrary("org.apache.camel:camel-undertow:2.+") // documented limitation
  latestDepTestLibrary("org.apache.camel:camel-aws:2.+") // documented limitation
  latestDepTestLibrary("org.apache.camel:camel-cassandraql:2.+") // documented limitation
  latestDepTestLibrary("org.apache.camel:camel-rabbitmq:2.+") // documented limitation
  latestDepTestLibrary("org.apache.camel:camel-sjms:2.+") // documented limitation
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":instrumentation:kafka:kafka-clients:kafka-clients-0.11:bootstrap"))
      implementation(project(":instrumentation:kafka:kafka-clients:kafka-clients-0.11:javaagent"))
      implementation(project(":instrumentation:kafka:kafka-clients:kafka-clients-common-0.11:library"))
      implementation(project(":instrumentation:jms:jms-common-1.1:bootstrap"))
      implementation(project(":instrumentation-api-incubator"))
      implementation(project(":javaagent-extension-api"))
      implementation(project(":javaagent-bootstrap"))

      implementation("org.apache.camel:camel-core:$camelversion")
      implementation("org.apache.camel:camel-aws:$camelversion")
      implementation("org.apache.camel:camel-http:$camelversion")
      implementation("org.apache.camel:camel-rabbitmq:$camelRabbitmqVersion") {
        exclude(group = "org.apache.camel", module = "camel-core")
      }
      implementation("org.apache.kafka:kafka-clients:0.11.0.0")
      implementation("javax.jms:jms-api:1.1-rev-1")
      implementation("io.opentelemetry:opentelemetry-extension-trace-propagators")
      implementation("io.opentelemetry.contrib:opentelemetry-aws-xray-propagator")
    }
  }

  register<JvmTestSuite>("testSjmsWithoutCamelJms") {
    sources {
      java.setSrcDirs(sourceSets.test.get().java.srcDirs)
      resources.setSrcDirs(sourceSets.test.get().resources.srcDirs)
      compileClasspath += sourceSets.main.get().output
    }
    configurations.named(sources.compileClasspathConfigurationName) {
      extendsFrom(configurations.testCompileClasspath.get())
    }
    configurations.named(sources.runtimeClasspathConfigurationName) {
      extendsFrom(configurations.testRuntimeClasspath.get())
      exclude(group = "org.apache.camel", module = "camel-jms")
    }
  }

  val camelTestSettings = Action<Test> {
    if (otelProps.denyUnsafe) {
      enabled = false
    }
    jvmArgs("-Dotel.instrumentation.aws-sdk.experimental-span-attributes=true")

    // required on jdk17
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
    jvmArgs("-XX:+IgnoreUnrecognizedVMOptions")
  }

  executions("test") {
    configureEach(camelTestSettings)

    register("Experimental") {
      telemetryConfig("otel.instrumentation.camel.experimental-span-attributes", "true")
    }

    register("SpanKindBasedSuppression") {
      systemProperty("otel.instrumentation.common.span-suppression-strategy", "span-kind")
      filter {
        includeTestsMatching("*RestCamelTest")
        includeTestsMatching("*SingleServiceCamelTest")
        includeTestsMatching("*TwoServicesWithDirectClientCamelTest")
      }
    }

    register("ReceiveTelemetry") {
      telemetryConfig(
        "otel.instrumentation.common.messaging.experimental.receive-telemetry.enabled",
        "true",
      )
      filter {
        includeTestsMatching("*KafkaCamelTest")
      }
    }

    register("JmsDisabled") {
      jvmArgs("-Dotel.instrumentation.jms.enabled=false")
      systemProperty("testNoLowerMessaging", "true")
      filter {
        includeTestsMatching("*JmsCamelStandaloneTest")
        includeTestsMatching("*SjmsCamelTest")
        includeTestsMatching("*SjmsRegisteredListenerTest")
      }
    }

    register("CamelDisabled") {
      jvmArgs("-Dotel.instrumentation.camel.enabled=false")
      systemProperty("testCamelDisabled", "true")
      filter {
        includeTestsMatching("*SqsCamelTest.awsSdkSqsProducerToCamelSqsConsumer")
        includeTestsMatching("*KafkaCamelTest")
        includeTestsMatching("*SqsCamelOwnershipInstrumentationTest")
        includeTestsMatching("*RabbitCamelRegistrationInstrumentationTest")
      }
    }

    register("AdaptersDisabled") {
      jvmArgs("-Dotel.instrumentation.camel-kafka.enabled=false")
      jvmArgs("-Dotel.instrumentation.camel-rabbitmq.enabled=false")
      jvmArgs("-Dotel.instrumentation.camel-aws-sqs.enabled=false")
      systemProperty("testAdapterDisabled", "true")
      filter {
        includeTestsMatching("*KafkaCamelTest")
        includeTestsMatching("*SqsCamelOwnershipInstrumentationTest")
        includeTestsMatching("*RabbitCamelRegistrationInstrumentationTest")
      }
    }
  }

  executions("testSjmsWithoutCamelJms") {
    configureEach {
      camelTestSettings.execute(this)
      filter {
        includeTestsMatching("*SjmsCamelTest")
        includeTestsMatching("*SjmsRegisteredListenerTest")
      }
    }
  }
}

configurations.matching {
  it.name == "testRuntimeClasspath" || it.name == "testSjmsWithoutCamelJmsRuntimeClasspath"
}.configureEach {
  resolutionStrategy {
    // requires old logback (and therefore also old slf4j)
    force("ch.qos.logback:logback-classic:1.2.11")
    force("org.slf4j:slf4j-api:1.7.36")
  }
}

tasks.check {
  dependsOn(testing.suites)
}
