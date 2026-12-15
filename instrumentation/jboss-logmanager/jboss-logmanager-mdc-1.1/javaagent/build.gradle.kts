import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.javaagent-instrumentation")
}

muzzle {
  pass {
    group.set("org.jboss.logmanager")
    module.set("jboss-logmanager")
    versions.set("[1.1.0.GA,)")
    assertInverse.set(true)
  }
}

dependencies {
  library("org.jboss.logmanager:jboss-logmanager:1.1.0.GA")
}

testing.suites {
  executions("test") {
    register("LoggingKeys") {
      filter {
        includeTestsMatching("JbossLogmanagerMdcTest.traceCorrelationInLiveAndSnapshotMdc")
        includeTestsMatching("JbossLogmanagerMdcTest.nullTraceIdKeyPreservesApplicationValues")
      }
      jvmArgs("-Dotel.instrumentation.common.logging.trace-id-key=custom_trace_id")
      jvmArgs("-Dotel.instrumentation.common.logging.span-id-key=custom_span_id")
      jvmArgs("-Dotel.instrumentation.common.logging.trace-flags-key=custom_trace_flags")
    }
  }
}

if (otelProps.testLatestDeps) {
  otelJava {
    minJavaVersionSupported.set(JavaVersion.VERSION_11)
  }
}
