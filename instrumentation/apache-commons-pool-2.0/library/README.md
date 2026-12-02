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

Register a supported `GenericObjectPool` or `GenericKeyedObjectPool` with
`CommonsPoolTelemetry.registerMetrics` to collect these metrics:

| Metric | Description | Unit | Availability |
| --- | --- | --- | --- |
| `apache_commons_pool.object.count` | Number of objects by `apache_commons_pool.object.state` (`idle` or `used`). | `{object}` | Both pool types |
| `apache_commons_pool.object.idle.min` | Minimum number of idle objects allowed in the pool. | `{object}` | `GenericObjectPool` only |
| `apache_commons_pool.object.idle.max` | Maximum number of idle objects allowed in the pool. | `{object}` | `GenericObjectPool` only; omitted when unlimited |
| `apache_commons_pool.object.max` | Maximum number of objects allowed in the pool. | `{object}` | Both pool types; omitted when unlimited |
| `apache_commons_pool.object.pending_requests` | Number of requests currently waiting for an object from the pool. | `{request}` | Both pool types |
