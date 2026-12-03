# Settings for the Micrometer bridge instrumentation

| System property                                                         | Type    | Default | Description                                                                                                                                                                                                                                                 |
| ----------------------------------------------------------------------- | ------- | ------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `otel.instrumentation.micrometer.base-time-unit`                        | String  | `s`     | Set the base time unit for the OpenTelemetry `MeterRegistry` implementation. <details><summary>Valid values</summary>`ns`, `nanoseconds`, `us`, `microseconds`, `ms`, `milliseconds`, `s`, `seconds`, `min`, `minutes`, `h`, `hours`, `d`, `days`</details> |
| `otel.instrumentation.micrometer.prometheus-mode.enabled`               | Boolean | `false` | Enable the "Prometheus mode" this will simulate the behavior of Micrometer's PrometheusMeterRegistry. The instruments will be renamed to match Micrometer instrument naming, and the base time unit will be set to seconds.                                 |
| `otel.instrumentation.micrometer.experimental.histogram-gauges.enabled` | Boolean | `false` | Enables the generation of gauge-based Micrometer histograms for `DistributionSummary` and `Timer` instruments.                                                                                                                                              |

## Spring Boot Actuator

With the Actuator integration enabled, each Spring context owns an `otelMeterRegistry`
composite bean that forwards to the agent's shared registry without closing it on shutdown.
Spring's meter filters, registry customizers, and binders still affect the shared registry;
their configuration is not isolated between contexts.
`management.metrics.use-global-registry=false` disables Spring's global registration, not
the agent's direct registration with `Metrics.globalRegistry`.
