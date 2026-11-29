import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.javaagent-instrumentation")
}

// note that muzzle is not run against the current SNAPSHOT instrumentation-annotations, but this is
// ok because the tests are run against the current SNAPSHOT instrumentation-annotations which will
// catch any muzzle issues in SNAPSHOT instrumentation-annotations

muzzle {
  pass {
    group.set("io.opentelemetry")
    module.set("opentelemetry-instrumentation-annotations")
    versions.set("(,)")
  }
}

dependencies {
  compileOnly(project(":instrumentation-annotations-support"))

  // this instrumentation needs to do similar shading dance as opentelemetry-api-1.0 because
  // the @WithSpan annotation references the OpenTelemetry API's SpanKind class
  //
  // see the comment in opentelemetry-api-1.0.gradle for more details
  compileOnly(project(":opentelemetry-instrumentation-annotations-shaded-for-instrumenting", configuration = "shadow"))

  testCompileOnly("com.google.code.findbugs:annotations")

  testImplementation(project(":instrumentation-annotations"))
  testImplementation(project(":instrumentation-annotations-support"))
  testImplementation("net.bytebuddy:byte-buddy")
}

testing.suites {
  executions("test") {
    configureDefault {
      jvmArgs("-Dotel.instrumentation.opentelemetry-instrumentation-annotations.exclude-methods=io.opentelemetry.test.annotation.TracedWithSpan[ignored]")
    }
    register("Metadata") {
      filter {
        includeTestsMatching("WithSpanInstrumentationTest.deriveAutomaticName")
        includeTestsMatching("WithSpanInstrumentationTest.manualKind")
        includeTestsMatching("WithSpanInstrumentationTest.clientKind")
        includeTestsMatching("WithSpanInstrumentationTest.multipleSpans")
        includeTestsMatching("WithSpanInstrumentationTest.multipleSpansWithoutParent")
        includeTestsMatching("WithSpanInstrumentationTest.exceptionallyCompletedCompletionStage")
      }
    }
    register("DeclarativeConfig") {
      filter {
        includeTestsMatching("WithSpanInstrumentationTest.excludedMethod")
        includeTestsMatching("WithSpanInstrumentationTest.deriveAutomaticName")
      }
      jvmArgs(
        "-Dotel.config.file=$projectDir/src/test/resources/declarative-config.yaml"
      )
    }
  }
}
