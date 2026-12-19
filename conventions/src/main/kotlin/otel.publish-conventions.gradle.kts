import io.opentelemetry.instrumentation.gradle.OtelJavaExtension

plugins {
  `maven-publish`
  signing

  id("otel.japicmp-conventions")
}

publishing {
  publications {
    register<MavenPublication>("maven") {
      plugins.withId("java-platform") {
        from(components["javaPlatform"])
      }
      plugins.withId("java-library") {
        from(components["java"])
      }

      versionMapping {
        allVariants {
          fromResolutionResult()
        }
      }

      afterEvaluate {
        val mavenGroupId = project.extra.properties["mavenGroupId"] as String?
        if (mavenGroupId != null) {
          groupId = mavenGroupId
        }
        artifactId = artifactPrefix(project, base.archivesName.get()) + base.archivesName.get()

        if (groupId == "io.opentelemetry.instrumentation") {
          plugins.withId("otel.java-conventions") {
            val moduleName = project.the<OtelJavaExtension>().moduleName
            tasks.named<Jar>("jar") {
              inputs.property("moduleName", moduleName)
              manifest.attributes(mapOf("Automatic-Module-Name" to moduleName))
            }
          }
        }

        if (groupId != "io.opentelemetry.instrumentation" &&
          groupId != "io.opentelemetry.javaagent" &&
          groupId != "io.opentelemetry.javaagent.instrumentation") {
          throw GradleException("Unexpected groupId for this project or its parent ${project.parent}: $groupId")
        }

        pom.description.set(
          project.description
            ?: "Instrumentation of Java libraries using OpenTelemetry."
        )
      }

      pom {
        name.set("OpenTelemetry Instrumentation for Java")
        url.set("https://github.com/open-telemetry/opentelemetry-java-instrumentation")

        licenses {
          license {
            name.set("The Apache License, Version 2.0")
            url.set("http://www.apache.org/licenses/LICENSE-2.0.txt")
          }
        }

        developers {
          developer {
            id.set("opentelemetry")
            name.set("OpenTelemetry")
            url.set("https://github.com/open-telemetry/opentelemetry-java-instrumentation/discussions")
          }
        }

        scm {
          connection.set("scm:git:git@github.com:open-telemetry/opentelemetry-java-instrumentation.git")
          developerConnection.set("scm:git:git@github.com:open-telemetry/opentelemetry-java-instrumentation.git")
          url.set("git@github.com:open-telemetry/opentelemetry-java-instrumentation.git")
        }
      }
    }
  }

  repositories {
    maven {
      name = "ReleaseRepo"
      url = File(project.rootDir.path, "releaseRepo").toURI()
    }
  }
}

fun artifactPrefix(p: Project, archivesBaseName: String): String {
  if (archivesBaseName.startsWith("opentelemetry")) {
    return ""
  }
  if (p.name.startsWith("opentelemetry")) {
    return ""
  }
  if (p.name.startsWith("javaagent")) {
    return "opentelemetry-"
  }
  if (p.group == "io.opentelemetry.javaagent.instrumentation") {
    return "opentelemetry-javaagent-"
  }
  return "opentelemetry-"
}

// Sign only if we have a key to do so
val signingKey: String? = System.getenv("GPG_PRIVATE_KEY")
// Stub out entire signing block off of CI since Gradle provides no way of lazy configuration of
// signing tasks.
if (System.getenv("CI") != null && signingKey != null) {
  signing {
    useInMemoryPgpKeys(signingKey, System.getenv("GPG_PASSWORD"))
    sign(publishing.publications["maven"])
  }
}
