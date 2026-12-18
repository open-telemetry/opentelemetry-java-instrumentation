import io.opentelemetry.instrumentation.gradle.CheckMavenPublicationCoordinatesTask
import io.opentelemetry.instrumentation.gradle.CheckModuleNamesTask
import io.opentelemetry.instrumentation.gradle.OtelJavaExtension
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.asRequestBody
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import java.time.Duration
import java.util.Base64

plugins {
  id("idea")

  id("io.github.gradle-nexus.publish-plugin")
  id("otel.spotless-conventions")
  id("otel.resolve-latest-dep-versions")
  /* workaround for
  What went wrong:
  Could not determine the dependencies of task ':smoke-tests-otel-starter:spring-boot-3.2:bootJar'.
  > Could not create task ':smoke-tests-otel-starter:spring-boot-3.2:collectReachabilityMetadata'.
  > Cannot set the value of task ':smoke-tests-otel-starter:spring-boot-3.2:collectReachabilityMetadata' property 'metadataService' of type org.graalvm.buildtools.gradle.internal.GraalVMReachabilityMetadataService using a provider of type org.graalvm.buildtools.gradle.internal.GraalVMReachabilityMetadataService.

  See https://github.com/gradle/gradle/issues/17559#issuecomment-1327991512

  The plugin is conditionally applied in smoke-tests-otel-starter subprojects only when
  nativeTest is in the requested task names (see reusable-native-tests.yml).
   */
  id("org.graalvm.buildtools.native") apply false
}

buildscript {
  dependencies {
    classpath("com.squareup.okhttp3:okhttp:5.5.1")
    classpath("org.apache.commons:commons-lang3:3.22.0")
  }
}

apply(from = "version.gradle.kts")

nexusPublishing {
  packageGroup.set("io.opentelemetry")

  repositories {
    // see https://central.sonatype.org/publish/publish-portal-ossrh-staging-api/#configuration
    sonatype {
      nexusUrl.set(uri("https://ossrh-staging-api.central.sonatype.com/service/local/"))
      snapshotRepositoryUrl.set(uri("https://central.sonatype.com/repository/maven-snapshots/"))
      username.set(System.getenv("SONATYPE_USER"))
      password.set(System.getenv("SONATYPE_KEY"))
    }
  }

  connectTimeout.set(Duration.ofMinutes(5))
  clientTimeout.set(Duration.ofMinutes(30))

  transitionCheckOptions {
    // We have many artifacts so Maven Central takes a long time on its compliance checks. This sets
    // the timeout for waiting for the repository to close to a comfortable 50 minutes.
    maxRetries.set(300)
    delayBetween.set(Duration.ofSeconds(10))
  }
}

description = "OpenTelemetry instrumentations for Java"

if (project.findProperty("skipTests") as String? == "true") {
  subprojects {
    tasks.withType<Test>().configureEach {
      enabled = false
    }
  }
}

val mavenPublicationCoordinates = objects.listProperty<String>()
val publishedModuleNames = objects.mapProperty<String, String>()

subprojects {
  val projectPath = path
  pluginManager.withPlugin("maven-publish") {
    extensions.getByType<PublishingExtension>().publications
      .withType<MavenPublication>()
      .configureEach {
        val publication = this
        mavenPublicationCoordinates.add(provider {
          "${publication.groupId}:${publication.artifactId}:${publication.version}=$projectPath:${publication.name}"
        })
      }
  }
  pluginManager.withPlugin("otel.publish-conventions") {
    pluginManager.withPlugin("otel.java-conventions") {
      val moduleName = extensions.getByType<OtelJavaExtension>().moduleName
      val publication = extensions.getByType<PublishingExtension>().publications.named<MavenPublication>("maven")
      publishedModuleNames.putAll(publication.map {
        if (it.groupId == "io.opentelemetry.instrumentation") {
          mapOf(projectPath to moduleName.getOrElse(""))
        } else {
          emptyMap()
        }
      })
    }
  }
}

if (gradle.startParameter.taskNames.contains("listTestsInPartition")) {
  tasks {
    register<DefaultTask>("listTestsInPartition") {
      group = "Help"
      description = "List test tasks in given partition"

      // total of 4 partitions (see modulo 4 below)
      var testPartition = (project.findProperty("testPartition") as String?)?.toInt()
      if (testPartition == null) {
        throw GradleException("Test partition must be specified")
      } else if (testPartition < 0 || testPartition >= 4) {
        throw GradleException("Invalid test partition")
      }

      val partitionTasks = ArrayList<String>()
      var testPartitionCounter = 0
      subprojects {
        // relying on predictable ordering of subprojects
        // (see https://docs.gradle.org/current/dsl/org.gradle.api.Project.html#N14CB4)
        // since we are splitting these tasks across different github action jobs
        val enabled = testPartitionCounter++ % 4 == testPartition
        if (enabled) {
          val projectPath = this.path
          tasks.withType<Test>().configureEach {
            val taskPath = projectPath + ":" + this.name
            partitionTasks.add(taskPath)
          }
        }
      }

      doLast {
        File("test-tasks.txt").printWriter().use { writer ->
          partitionTasks.forEach { taskPath ->
            // smoke tests are run separately
            // :instrumentation:test runs all instrumentation tests
            if (taskPath != ":smoke-tests:test" && taskPath != ":instrumentation:test") {
              writer.println(taskPath)
            }
          }
        }
      }

      // disable all tasks to stop build
      subprojects {
        tasks.configureEach {
          enabled = false
        }
      }
    }
  }

  // disable all tasks to stop build
  project.tasks.configureEach {
    if (this.name != "listTestsInPartition") {
      enabled = false
    }
  }
}

tasks {
  val stableVersion = version.toString().replace("-alpha", "")

  val checkMavenPublicationCoordinates = register<CheckMavenPublicationCoordinatesTask>("checkMavenPublicationCoordinates") {
    group = "Verification"
    description = "Checks that Maven publications have unique coordinates"
    publicationCoordinates.set(mavenPublicationCoordinates)
  }

  val checkModuleNames = register<CheckModuleNamesTask>("checkModuleNames") {
    group = "Verification"
    description = "Checks that Java publications in io.opentelemetry.instrumentation have valid, unique module names"
    moduleNames.set(publishedModuleNames)
  }

  subprojects {
    tasks.matching { it.name == "check" }.configureEach {
      dependsOn(checkMavenPublicationCoordinates, checkModuleNames)
    }
    tasks.withType<PublishToMavenRepository>().configureEach {
      dependsOn(checkMavenPublicationCoordinates, checkModuleNames)
    }
    tasks.withType<PublishToMavenLocal>().configureEach {
      dependsOn(checkModuleNames)
    }
  }

  register<DefaultTask>("generateFossaConfiguration") {
    group = "Help"
    description = "Generate .fossa.yml configuration file"

    // Capture the project paths at configuration time to avoid serializing Gradle script objects
    val projectPaths = rootProject.subprojects
      .sortedBy { it.findProperty("archivesName") as String? }
      .filter { !it.name.startsWith("bom") }
      .filter { it.plugins.hasPlugin("maven-publish") }
      .map { it.path }

    val outputFile = layout.projectDirectory.file(".fossa.yml")
    outputs.file(outputFile)

    doLast {
      outputFile.asFile.printWriter().use { writer ->
        writer.println("version: 3")
        writer.println()
        writer.println("targets:")
        writer.println("  only:")
        writer.println("    # only scanning the modules which are published")
        writer.println("    # (as opposed to internal testing modules")
        projectPaths.forEach { path ->
          writer.println("    - type: gradle")
          writer.println("      path: ./")
          writer.println("      target: '$path'")
        }
        writer.println()
        writer.println("experimental:")
        writer.println("  gradle:")
        writer.println("    configurations-only:")
        writer.println("      # consumer will only be exposed to these dependencies")
        writer.println("      - runtimeClasspath")
      }
    }
  }

  val generateReleaseBundle = register<Zip>("generateReleaseBundle") {
    dependsOn(project.tasks.withType<PublishToMavenRepository>())
    from("releaseRepo")

    exclude("**/maven-metadata.*")
    duplicatesStrategy = DuplicatesStrategy.FAIL
    includeEmptyDirs = false
    archiveFileName.set("release-bundle-$stableVersion.zip")
  }

  register<DefaultTask>("uploadReleaseBundle") {
    dependsOn(generateReleaseBundle)
    val bundleFile = generateReleaseBundle.flatMap { it.archiveFile }
    doFirst {
      val username = System.getenv("SONATYPE_USER") ?: throw GradleException("Sonatype user not set")
      val password = System.getenv("SONATYPE_KEY") ?: throw GradleException("Sonatype key not set")
      val token = Base64.getEncoder().encodeToString("$username:$password".toByteArray())

      var query = "?name=opentelemetry-java-instrumentation-$stableVersion"
      query += "&publishingType=AUTOMATIC"

      val bundle = bundleFile.get().asFile
      val httpClient = OkHttpClient()

      val request = okhttp3.Request.Builder()
        .url("https://central.sonatype.com/api/v1/publisher/upload$query")
        .post(
          okhttp3.MultipartBody.Builder().addFormDataPart(
            "bundle",
            bundle.name,
            bundle.asRequestBody("application/zip".toMediaType())
          ).build()
        )
        .header("authorization", "Bearer $token")
        .build()

      httpClient.newCall(request).execute().use { response ->
        if (response.code != 201) throw GradleException("Unexpected response status ${response.code} while uploading the release bundle")
        println("Uploaded deployment ${response.body.string()}")
      }
    }
  }
}
