pluginManagement {
  repositories {
    gradlePluginPortal()
    maven {
      name = "sonatype"
      url = uri("https://central.sonatype.com/repository/maven-snapshots/")
      content {
        includeGroupAndSubgroups("io.opentelemetry")
      }
    }
  }
}

rootProject.name = "opentelemetry-java-instrumentation-extension-demo"
