---
applyTo: "**/*.java,**/*.kt,**/*.scala,**/*.groovy"
---

# Logging instrumentation

Apply these rules to instrumentation that adds context to log events, such as MDC or ThreadContext
entries, and to appenders and bridges that export log events to OpenTelemetry.

- The trace ID, span ID, and trace flags under their configured keys come from one source. If the
  application hasn't set the trace ID key and a valid span is available, the span supplies all
  three. Otherwise, the application's correlation fields stay as supplied.

- Enabled baggage and selected resource attributes are added whether or not the span supplies the
  correlation fields. Resource attributes don't need a captured context.

- On keys other than the correlation keys, opted-in baggage and resource values win over same-key
  application values.

- Log attributes captured from MDC or ThreadContext carry the application's values, not values
  that instrumentation added, including baggage. Instrumentation adds those values for formatted
  log output. The OpenTelemetry log data model has dedicated log record fields for trace context
  and puts resource attributes on the resource, so copying them into log attributes only
  duplicates them.

- These rules don't require extra copies or snapshots per log event, tracking where each value
  came from, or replacing the logging framework's own merge of context entries. For example,
  Log4j 2 merges entries from its context data providers with ThreadContext and decides which
  value wins on a shared key. Its appender sees only the merged result, so exported attributes
  can include enriched values. Filtering merged context by key can discard values the application
  supplied.
