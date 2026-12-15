---
applyTo: "**/*.java,**/*.kt,**/*.scala,**/*.groovy"
---

# Logging instrumentation

Apply these rules to instrumentation that adds context to log events, such as MDC or ThreadContext
entries, and to appenders and bridges that export log events to OpenTelemetry.

## Required

- Use only the configured trace ID key to detect application-supplied correlation. If the key is
  present in the application context that instrumentation reads, write no correlation fields.
  Otherwise, if a valid span is available, write its trace ID, span ID, and trace flags under their
  configured keys.

  Behavior is unspecified when a configured correlation key matches a baggage or resource key.
  Don't add handling for that case or report it.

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

- When the logging framework merges context entries itself, prefer the correlation and precedence
  that instrumentation would produce if it owned the merge. For example, Log4j 2 may keep an
  application `span_id` or `trace_flags` alongside a trace ID supplied by instrumentation without
  violating the required write rule.

- When the appender sees only merged context, exported attributes still exclude injected entries.
  Filtering merged context by key can discard values the application supplied.
