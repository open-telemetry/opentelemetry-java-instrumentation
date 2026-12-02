# Library Instrumentation for Apache Commons Pool version 2.0 and higher

Provides OpenTelemetry instrumentation for [Apache Commons Pool](https://commons.apache.org/proper/commons-pool/).

## Quickstart

### Add these dependencies to your project

Replace `OPENTELEMETRY_VERSION` with the latest release.

For Maven, add to your `pom.xml` dependencies:

```xml
<dependency>
  <groupId>io.opentelemetry.instrumentation</groupId>
  <artifactId>opentelemetry-apache-commons-pool-2.0</artifactId>
  <version>OPENTELEMETRY_VERSION</version>
</dependency>
```

For Gradle, add to your dependencies:

```groovy
implementation("io.opentelemetry.instrumentation:opentelemetry-apache-commons-pool-2.0:OPENTELEMETRY_VERSION")
```

### Usage

Register supported `GenericObjectPool` or `GenericKeyedObjectPool` instances for metrics collection.
The pool name must be stable and unique.

```java
CommonsPoolTelemetry telemetry = CommonsPoolTelemetry.create(openTelemetry);

telemetry.registerMetrics(pool, "my-pool");

// When done:
telemetry.unregisterMetrics(pool);
```

## Metrics

These metrics are Apache Commons Pool specific and do not currently follow OpenTelemetry semantic conventions.

See the `apache-commons-pool-2.0` entry and its metric references in the
[generated instrumentation catalog](../../../docs/instrumentation-list.yaml) for metric names,
descriptions, units, and attributes.

The `apache_commons_pool.object.idle.min` and `apache_commons_pool.object.idle.max` metrics are
reported only for `GenericObjectPool`, not `GenericKeyedObjectPool`.
