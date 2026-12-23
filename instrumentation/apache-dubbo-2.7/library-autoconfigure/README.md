# Autoconfigured Library Instrumentation for Apache Dubbo version 2.7 and higher

Provides OpenTelemetry instrumentation for Apache Dubbo RPC clients and servers.

## Quickstart

### Add these dependencies to your project

Replace `OPENTELEMETRY_VERSION` with the [latest release](https://central.sonatype.com/artifact/io.opentelemetry.instrumentation/opentelemetry-apache-dubbo-2.7-autoconfigure).

For Maven, add to your `pom.xml` dependencies:

```xml
<dependencies>
  <dependency>
    <groupId>io.opentelemetry.instrumentation</groupId>
    <artifactId>opentelemetry-apache-dubbo-2.7-autoconfigure</artifactId>
    <version>OPENTELEMETRY_VERSION</version>
    <scope>runtime</scope>
  </dependency>
</dependencies>
```

For Gradle, add to your dependencies:

```kotlin
runtimeOnly("io.opentelemetry.instrumentation:opentelemetry-apache-dubbo-2.7-autoconfigure:OPENTELEMETRY_VERSION")
```

### Usage

Register your configured OpenTelemetry SDK with `GlobalOpenTelemetry` before creating Dubbo consumers
or exporting providers. If SDK setup has not already registered it, call
`GlobalOpenTelemetry.set(openTelemetry)` once with your configured instance.

Dubbo discovers and activates the tracing filters for consumers and providers automatically. No
explicit filter registration is needed.
