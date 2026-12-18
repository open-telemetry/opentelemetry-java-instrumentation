plugins {
  id("otel.library-instrumentation")
}

otelJava.moduleName.set("io.opentelemetry.instrumentation.jetty.httpclient.v9_2")

// Jetty client 9.2 is the best starting point, HttpClient.send() is stable there
val jettyVers_base9 = "9.2.0.v20140526"

dependencies {
  library("org.eclipse.jetty:jetty-client:$jettyVers_base9")

  testImplementation(project(":instrumentation:jetty-httpclient:jetty-httpclient-9.2:testing"))

  latestDepTestLibrary("org.eclipse.jetty:jetty-client:9.+") // documented limitation
}

testing.suites {
  // regression test for https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/16405
  register<JvmTestSuite>("testDemandedContentListener") {
    sources {
      java {
        setSrcDirs(listOf("src/test/java"))
      }
    }
    dependencies {
      implementation(project())
      implementation(project(":instrumentation:jetty-httpclient:jetty-httpclient-9.2:testing"))
      // Test the first and last Jetty versions affected by the DemandedContentListener bug.
      val jettyVersion = baseVersion("9.4.24.v20191120").orLatest("9.4.43.v20210629")
      implementation("org.eclipse.jetty:jetty-client:$jettyVersion")
    }
  }
}

tasks {
  check {
    dependsOn(testing.suites)
  }
}
