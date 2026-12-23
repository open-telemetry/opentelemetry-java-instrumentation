plugins {
  java
  id("com.diffplug.spotless")
}

version = rootProject.version

repositories {
  mavenCentral()
  maven {
    name = "sonatype"
    url = uri("https://central.sonatype.com/repository/maven-snapshots/")
    content {
      includeGroupAndSubgroups("io.opentelemetry")
    }
  }
}

spotless {
  java {
    googleJavaFormat("1.36.1")
    licenseHeaderFile(rootProject.file("../../buildscripts/spotless.license.java"), "(package|import|public)")
    target("src/**/*.java")
  }
}

dependencies {
  implementation(platform("io.opentelemetry:opentelemetry-bom:$opentelemetrySdkVersion"))

  // these serve as a test of the instrumentation boms
  implementation(platform("io.opentelemetry.instrumentation:opentelemetry-instrumentation-bom:$opentelemetryJavaagentVersion"))
  implementation(platform("io.opentelemetry.instrumentation:opentelemetry-instrumentation-bom-alpha:$opentelemetryJavaagentAlphaVersion"))

  testImplementation("org.mockito:mockito-core:5.25.0")

  testImplementation(enforcedPlatform("org.junit:junit-bom:5.14.5"))
  testImplementation("org.junit.jupiter:junit-jupiter-api")
  testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine")
  testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks {
  test {
    useJUnitPlatform()
  }

  compileJava {
    options.release.set(8)
  }
}
