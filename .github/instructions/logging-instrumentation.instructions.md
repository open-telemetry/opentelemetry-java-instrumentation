---
applyTo: "**/*.java,**/*.kt,**/*.scala,**/*.groovy"
---

# Logging instrumentation

Apply these rules to instrumentation that adds context to log events, such as MDC or ThreadContext
entries, and to appenders and bridges that export log events to OpenTelemetry.

## Required

- The trace ID, span ID, and trace flags under their configured keys come from one source. If the
  application hasn't set the trace ID key and a valid span is available, the span supplies all
  three. Otherwise, the application's correlation fields stay as supplied.

- Behavior is unspecified when a configured correlation key matches a baggage or resource key.
  Instrumentation doesn't need to handle that case, for example by filtering reserved keys on
  every log event.

- Enabled baggage and selected resource attributes are added whether or not the span supplies the
  correlation fields. Resource attributes don't need a captured context.

- Where instrumentation applies context values itself, opted-in baggage and resource values win
  over same-key application values on keys other than the correlation keys.

- When the appender can read the application's context separately from enrichment, log
  attributes captured from MDC or ThreadContext contain only application-supplied values. Copying
  trace or resource values into log attributes is redundant and doesn't populate the log record's
  trace fields or its associated resource. Log records can include baggage without capturing it
  from MDC or ThreadContext.

## Lower priority

These rules can yield when meeting them would need per-event copies or snapshots, tracking where
each value came from, or replacing the logging framework's own merge of context entries.

- When the logging framework merges context entries itself, the merged event still meets the
  correlation and precedence rules. For example, Log4j 2 merges entries from its context data
  providers with ThreadContext, and provider order decides which value wins.

- When the appender sees only merged context, exported attributes still exclude injected entries.
  Filtering merged context by key can discard values the application supplied.
