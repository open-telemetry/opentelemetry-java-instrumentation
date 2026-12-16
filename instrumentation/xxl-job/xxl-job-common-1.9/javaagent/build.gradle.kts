plugins {
  id("otel.javaagent-instrumentation")
}

base.archivesName.set("xxl-job-common-1.9.2")

dependencies {
  compileOnly("com.xuxueli:xxl-job-core:2.1.2")
}
