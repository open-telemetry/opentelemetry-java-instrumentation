import io.opentelemetry.instrumentation.gradle.executions
import io.opentelemetry.instrumentation.gradle.unitTests

plugins {
  id("otel.javaagent-instrumentation")
  id("otel.nullaway-conventions")
}

muzzle {
  pass {
    coreJdk.set(true)
  }
}

dependencies {
  compileOnly("com.google.auto.value:auto-value-annotations")
  annotationProcessor("com.google.auto.value:auto-value")

  testImplementation("com.newrelic.agent.java:newrelic-api:5.14.0")
  testImplementation("io.opentracing.contrib.dropwizard:dropwizard-opentracing:0.2.2") {
    isTransitive = false
  }
  testImplementation("com.datadoghq:dd-trace-api:1.43.0")
  testImplementation("com.signalfx.public:signalfx-trace-api:0.48.0-sfx8")
  // Old and new versions of kamon use different packages for Trace annotation
  testImplementation("io.kamon:kamon-annotation_2.11:0.6.7") {
    isTransitive = false
  }
  testImplementation("io.kamon:kamon-annotation-api:2.1.4")
  testImplementation("com.appoptics.agent.java:appoptics-sdk:6.20.1")
  testImplementation("com.tracelytics.agent.java:tracelytics-api:5.0.10")
  testImplementation("org.springframework.cloud:spring-cloud-sleuth-core:2.2.4.RELEASE") {
    isTransitive = false
  }
  // For some annotations used by sleuth
  testCompileOnly("org.springframework:spring-core:4.3.30.RELEASE")
}

testing.suites {
  unitTests {
    dependencies {
      implementation(project(":javaagent-extension-api"))
    }
  }

  executions("test") {
    register("IncludeProperty") {
      filter {
        includeTestsMatching("ConfiguredTraceAnnotationsTest")
      }
      include("**/ConfiguredTraceAnnotationsTest.*")
      jvmArgs("-Dotel.instrumentation.external-annotations.include=io.opentelemetry.javaagent.instrumentation.external.annotations.OuterClass\$InterestingMethod")
    }

    register("DeclarativeConfigInclude") {
      filter {
        includeTestsMatching("ConfiguredTraceAnnotationsTest")
      }
      include("**/ConfiguredTraceAnnotationsTest.*")
      jvmArgs(
        "-Dotel.config.file=$projectDir/src/test/resources/declarative-config-include.yaml"
      )
    }

    register("ExcludeMethodsProperty") {
      filter {
        includeTestsMatching("TracedMethodsExclusionTest")
      }
      include("**/TracedMethodsExclusionTest.*")
      jvmArgs(
        "-Dotel.instrumentation.external-annotations.exclude-methods=io.opentelemetry.javaagent.instrumentation.external.annotations.TracedMethodsExclusionTest\$TestClass[excluded,annotatedButExcluded]"
      )
    }

    register("DeclarativeConfigExcludeMethods") {
      filter {
        includeTestsMatching("TracedMethodsExclusionTest")
      }
      include("**/TracedMethodsExclusionTest.*")
      jvmArgs(
        "-Dotel.config.file=$projectDir/src/test/resources/declarative-config-exclude-methods.yaml"
      )
    }

    configureDefault {
      filter {
        excludeTestsMatching("ConfiguredTraceAnnotationsTest")
        excludeTestsMatching("TracedMethodsExclusionTest")
        if (otelProps.collectMetadata) {
          // Collect the span shape without the fixture's custom attribute keys.
          includeTestsMatching("TraceAnnotationsTest.testAnonymousClassAnnotations")
        }
      }
    }
  }
}
