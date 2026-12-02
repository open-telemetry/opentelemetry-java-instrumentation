plugins {
  id("otel.java-conventions")

  war
}

base.archivesName.set("testing-webapp")

description = "JMX metrics - test web application"

dependencies {
  // use both servlet APIs to provide compatibility with most containers before/after Jakarta renaming
  compileOnly("jakarta.servlet:jakarta.servlet-api:5.0.0")
  compileOnly("javax.servlet:javax.servlet-api:4.0.1")
}

configurations.create("testWebApp") {
  isCanBeConsumed = true
  isCanBeResolved = false
}

artifacts {
  add("testWebApp", tasks.named("war"))
}
