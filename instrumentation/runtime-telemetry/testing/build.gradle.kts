plugins {
  id("otel.java-conventions")

  war
}

configurations.create("testWar") {
  isCanBeConsumed = true
  isCanBeResolved = false
}

tasks.war {
  archiveFileName.set("app.war")
  manifest {
    attributes(
      "Implementation-Title" to "Dummy App",
      "Implementation-Vendor" to "OpenTelemetry",
    )
  }
}

artifacts {
  add("testWar", tasks.war)
}
