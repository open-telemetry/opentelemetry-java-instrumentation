# Settings for the Log4j MDC instrumentation

| System property                                            | Type    | Default       | Description                                                                                                                                                                                                                                                        |
| ---------------------------------------------------------- | ------- | ------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `otel.instrumentation.logging.pattern-injection.enabled`   | Boolean | `false`       | Add missing correlation fields to text patterns. See [automatic text log correlation](../../../../../docs/logging-pattern-injection.md).                                                                                                                           |
| `otel.instrumentation.log4j-context-data.baggage.included` | List    | Empty         | Comma-separated list of case-sensitive glob patterns for baggage keys to add. `*` matches any number of characters and `?` matches one character. No baggage entries are added unless included or excluded patterns are configured. `*` includes all keys.         |
| `otel.instrumentation.log4j-context-data.baggage.excluded` | List    | Empty         | Comma-separated list of case-sensitive glob patterns for baggage keys not to add. Excluded patterns take precedence over included patterns. If only excluded patterns are configured, all other baggage entries are added, which may expose sensitive information. |
| `otel.instrumentation.common.mdc.resource-attributes`      | String  |               | Comma separated list of resource attributes to expose through MDC.                                                                                                                                                                                                 |
| `otel.instrumentation.common.logging.trace-id-key`         | String  | `trace_id`    | Customize MDC key name for the trace id.                                                                                                                                                                                                                           |
| `otel.instrumentation.common.logging.span-id-key`          | String  | `span_id`     | Customize MDC key name for the span id.                                                                                                                                                                                                                            |
| `otel.instrumentation.common.logging.trace-flags-key`      | String  | `trace_flags` | Customize MDC key name for the trace flags.                                                                                                                                                                                                                        |

## Baggage entries

Patterns match the original baggage key before the `baggage.` prefix is added. For example,
`tenant.*` matches `tenant.id`, which you can read as `%X{baggage.tenant.id}` in a Log4j pattern.

## How these values are exposed

The values above are supplied through a Log4j `ContextDataProvider`, which is called when a log
event is created. They are not written into `ThreadContext`, so while log patterns and appenders can
read them, `ThreadContext.get("baggage.tenant.id")` from application code returns `null`.

## Baggage propagation

This instrumentation only reads baggage; it has nothing to do with context propagation, and it never
adds entries to baggage. To propagate values between services you need to put them into baggage
yourself, see the [Baggage API](https://opentelemetry.io/docs/languages/java/api/#baggage) docs.
