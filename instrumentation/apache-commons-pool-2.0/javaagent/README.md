# Auto-instrumentation for Apache Commons Pool version 2.0 and higher

Provides OpenTelemetry auto-instrumentation
for [Apache Commons Pool](https://commons.apache.org/proper/commons-pool/).

Its metrics are off by default because they do not currently follow
OpenTelemetry semantic conventions.

The `apache_commons_pool.pool.name` attribute uses the configured JMX name prefix. An `unknown`
fallback is used when the prefix is null or empty. Keyed pool names use the `keyed-` prefix.
Applications with multiple pools should configure unique JMX name prefixes.

## Settings

| System property                                                      | Type    | Default | Description                                                                                   |
| -------------------------------------------------------------------- | ------- | ------- | --------------------------------------------------------------------------------------------- |
| `otel.instrumentation.apache-commons-pool.emit-experimental-metrics` | Boolean | `false` | Emits experimental object pool metrics. This does not override module disables or allowlists. |
