plugins {
  id("otel.javaagent-instrumentation")
}

base.archivesName.set("${base.archivesName.get()}-common")

dependencies {
  bootstrap(project(":instrumentation:executors:bootstrap"))
}
