---
applyTo: "**/*.java,**/*.kt,**/*.scala,**/*.groovy"
---

# Logging instrumentation

Apply these rules to instrumentation that adds context to log events, such as MDC or ThreadContext
entries, and to appenders and bridges that export log events to OpenTelemetry.

## Log event context

- The trace ID, span ID, and trace flags under their configured keys come from one source. If the
  application hasn't set the trace ID key and a valid span is available, the span supplies all
  three. Otherwise, the application's correlation fields stay as supplied.

- Baggage and selected resource attributes don't depend on trace correlation. Resource attributes
  don't depend on the captured context either.

- On keys other than the correlation keys, opted-in baggage and resource values win over same-key
  application values.

## OpenTelemetry log export

- Log attributes captured from MDC or ThreadContext carry the application's values, not copies
  of trace or resource values added by instrumentation. In OTLP, trace context belongs in the log
  record's dedicated fields and resource attributes belong on the associated resource. Copies in
  log attributes are redundant and don't populate either.

## Implementation cost

- These rules don't require extra copies or snapshots per log event, tracking where each value
  came from, or replacing the logging framework's own merge of context entries. For example,
  Log4j 2 merges entries from its context data providers with ThreadContext and decides which
  value wins on a shared key. Its appender sees only the merged result, so exported attributes
  can include enriched values. Filtering merged context by key can discard values the application
  supplied.
