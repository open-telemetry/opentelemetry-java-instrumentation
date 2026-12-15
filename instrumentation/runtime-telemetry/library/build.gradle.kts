import io.opentelemetry.instrumentation.gradle.executions

plugins {
  id("otel.library-instrumentation")
  id("org.graalvm.buildtools.native")
}

val mrJarVersions = listOf(17)
val testJavaVersion = otelProps.testJavaVersion ?: JavaVersion.current()

dependencies {
  implementation(project(":instrumentation-api"))
  implementation(project(":instrumentation-api-incubator"))

  testImplementation("io.opentelemetry:opentelemetry-sdk-testing")
  testImplementation("io.github.netmikey.logunit:logunit-jul")
}

for (version in mrJarVersions) {
  sourceSets {
    create("java$version") {
      java {
        setSrcDirs(listOf("src/main/java$version"))
      }
    }
  }

  tasks {
    named<JavaCompile>("compileJava${version}Java") {
      sourceCompatibility = "$version"
      targetCompatibility = "$version"
      options.release.set(version)
    }
  }

  configurations {
    named("java${version}Implementation") {
      extendsFrom(configurations["implementation"])
    }
    named("java${version}CompileOnly") {
      extendsFrom(configurations["compileOnly"])
    }
  }

  dependencies {
    // Common to reference classes in main sourceset from Java 17 one
    add("java${version}Implementation", files(sourceSets.main.get().output.classesDirs))
  }
}

testing.suites {
  register<JvmTestSuite>("testJava17") {
    dependencies {
      implementation(sourceSets.test.get().output)
      implementation(sourceSets["java17"].output)
      implementation(sourceSets.main.get().output)
    }

    project.configurations.named(sources.implementationConfigurationName) {
      extendsFrom(configurations["testImplementation"])
    }
    project.configurations.named(sources.runtimeOnlyConfigurationName) {
      extendsFrom(configurations["testRuntimeOnly"])
    }
    project.tasks.named<JavaCompile>(sources.compileJavaTaskName) {
      sourceCompatibility = "17"
      targetCompatibility = "17"
      options.release.set(17)
    }
  }

  register<JvmTestSuite>("testJava21") {
    dependencies {
      implementation(sourceSets.test.get().output)
      implementation(sourceSets["java17"].output)
      implementation(sourceSets["testJava17"].output)
      implementation(sourceSets.main.get().output)
    }

    project.configurations.named(sources.implementationConfigurationName) {
      extendsFrom(configurations["testImplementation"])
    }
    project.configurations.named(sources.runtimeOnlyConfigurationName) {
      extendsFrom(configurations["testRuntimeOnly"])
    }
    project.tasks.named<JavaCompile>(sources.compileJavaTaskName) {
      sourceCompatibility = "21"
      targetCompatibility = "21"
      options.release.set(21)
    }
  }

  register<JvmTestSuite>("testNativeImage") {
    dependencies {
      implementation(project())
      implementation(project(":instrumentation-api"))
      implementation("io.opentelemetry:opentelemetry-sdk-testing")
    }

    project.tasks.named<JavaCompile>(sources.compileJavaTaskName) {
      options.release.set(17)
    }
  }

  executions("testJava17") {
    val jfrProfiles = mapOf(
      "BufferMetricTest" to listOf("jvm.buffer.*"),
      "CodeCacheMemoryInitMetricTest" to listOf("jvm.memory.init"),
      "JfrClassesLoadedCountTest" to listOf("jvm.class.*"),
      "JfrCpuLockTest" to listOf("jvm.cpu.longlock"),
      "JfrOverallCpuLoadHandlerTest" to listOf("jvm.cpu.recent_utilization", "jvm.system.cpu.utilization"),
      "JfrThreadCountTest" to listOf("jvm.thread.count"),
      "MetaspaceMemoryCommittedMetricTest" to listOf("jvm.memory.committed"),
      "MetaspaceMemoryLimitMetricTest" to listOf("jvm.memory.limit"),
      "MetaspaceMemoryUsageMetricTest" to listOf("jvm.memory.used"),
    )

    configureEach {
      if (!testJavaVersion.isCompatibleWith(JavaVersion.VERSION_17)) {
        enabled = false
      }
    }

    configureDefault {
      filter {
        jfrProfiles.keys.forEach { excludeTestsMatching("*$it") }
        excludeTestsMatching("*G1GcMemoryMetricTest")
        excludeTestsMatching("*SerialGcMemoryMetricTest")
        excludeTestsMatching("*PsGcMemoryMetricTest")
      }
    }

    jfrProfiles.forEach { (testClass, metrics) ->
      register(testClass.removeSuffix("Test")) {
        filter {
          includeTestsMatching(testClass)
        }
        include("**/$testClass.*")
        val included = metrics.joinToString(", ") { "\"$it\"" }
        systemProperty(
          "metadataConfig",
          "Experimental.setJfrMetrics(builder, IncludeExclude.builder().setIncluded($included).build())",
        )
      }
    }

    register("G1") {
      filter {
        includeTestsMatching("*G1GcMemoryMetricTest*")
      }
      include("**/*G1GcMemoryMetricTest.*")
      jvmArgs("-XX:+UseG1GC")
      systemProperty(
        "metadataConfig",
        "Experimental.setJfrMetrics(builder, IncludeExclude.builder().setIncluded(\"jvm.gc.duration\", \"jvm.memory.*\").build())",
      )
    }

    register("PS") {
      filter {
        includeTestsMatching("*PsGcMemoryMetricTest*")
      }
      include("**/*PsGcMemoryMetricTest.*")
      jvmArgs("-XX:+UseParallelGC")
      systemProperty(
        "metadataConfig",
        "Experimental.setJfrMetrics(builder, IncludeExclude.builder().setIncluded(\"jvm.gc.duration\", \"jvm.memory.*\").build())",
      )
    }

    register("Serial") {
      filter {
        includeTestsMatching("*SerialGcMemoryMetricTest*")
      }
      include("**/*SerialGcMemoryMetricTest.*")
      jvmArgs("-XX:+UseSerialGC")
      systemProperty(
        "metadataConfig",
        "Experimental.setJfrMetrics(builder, IncludeExclude.builder().setIncluded(\"jvm.gc.duration\").build())",
      )
    }
  }

  executions("testJava21") {
    configureEach {
      systemProperty(
        "metadataConfig",
        "Experimental.setJfrMetrics(builder, IncludeExclude.builder().setIncluded(\"jvm.thread.virtual.pinned\").build())",
      )
      if (!testJavaVersion.isCompatibleWith(JavaVersion.VERSION_21)) {
        enabled = false
      }
    }
  }

  executions("testNativeImage") {
    configureEach {
      if (!testJavaVersion.isCompatibleWith(JavaVersion.VERSION_17)) {
        enabled = false
      }
    }
  }
}

graalvmNative {
  val testNativeImage = testing.suites.named<JvmTestSuite>("testNativeImage")
  registerTestBinary("runtimeTelemetryTest") {
    forTestTask(tasks.named<Test>(testNativeImage.name))
    usingSourceSet(testNativeImage.get().sources)
  }

  binaries.named("runtimeTelemetryTest") {
    quickBuild.set(true)
    buildArgs.addAll("--gc=serial", "--enable-monitoring=jfr")
    resources.autodetect()
  }

  // See https://github.com/graalvm/native-build-tools/issues/572
  metadataRepository {
    enabled.set(false)
  }

  toolchainDetection.set(false)
}

tasks.named("nativeTest") {
  // Run the dedicated suite, not the regular JVM unit tests.
  enabled = false
  setDependsOn(listOf("nativeRuntimeTelemetryTest"))
}

tasks.named("nativeTestCompile") {
  enabled = false
}

// See https://github.com/gradle/gradle/issues/17559
tasks.named("collectReachabilityMetadata") {
  enabled = false
}

tasks {
  withType(Jar::class) {
    val sourcePathProvider = if (name == "jar") {
      { ss: SourceSet? -> ss?.output }
    } else if (name == "sourcesJar") {
      { ss: SourceSet? -> ss?.java }
    } else {
      { project.objects.fileCollection() }
    }

    for (version in mrJarVersions) {
      into("META-INF/versions/$version") {
        from(sourcePathProvider(sourceSets["java$version"]))
      }
    }
    manifest.attributes(
      "Multi-Release" to "true",
    )
  }

  check {
    dependsOn(testing.suites)
  }
}
