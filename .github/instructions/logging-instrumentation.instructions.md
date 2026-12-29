---
applyTo: "instrumentation/java-util-logging/**/*,instrumentation/jboss-logmanager/**/*,instrumentation/log4j/**/*,instrumentation/logback/**/*,instrumentation/spring/spring-boot-autoconfigure/**/logging/**/*"
---

# Logging instrumentation

Apply these rules to instrumentation that adds context to log events, such as MDC or ThreadContext
entries, and to appenders and bridges that export log events to OpenTelemetry. These rules apply
independently to library and Java agent instrumentation. Their interaction when both are enabled
is unspecified and does not require test coverage.

## Required

- Use only the configured trace ID key to detect application-supplied correlation. If the key is
  present in the application context that instrumentation reads, write no correlation fields.
  Otherwise, if a valid span is available, write its trace ID, span ID, and trace flags under their
  configured keys.

  Behavior is unspecified when a configured correlation key matches a baggage or resource key.
  Don't add handling for that case or report it.

- Enabled baggage and selected resource attributes are added whether or not correlation fields
  were written. Resource attributes are added even when no OpenTelemetry context was captured
  for the log event.

- When instrumentation controls the merge with application context, opted-in baggage and resource
  values win over same-key application values.

- When the appender can read the application's context separately from enrichment, log
  attributes captured from MDC or ThreadContext contain only application-supplied values. Copying
  trace or resource values into log attributes is redundant and doesn't populate the log record's
  trace fields or its associated resource.

## Lower priority

These rules can yield when meeting them would need per-event copies or snapshots, tracking where
each value came from, or replacing the logging framework's own merge of context entries.

- When the logging framework merges context entries itself, prefer the correlation and precedence
  that instrumentation would produce if it owned the merge. For example, Log4j 2 may keep an
  application `span_id` or `trace_flags` alongside a trace ID supplied by instrumentation without
  violating the required write rule.

- When the appender sees only merged context, prefer excluding injected entries from exported
  attributes. Don't filter by key if that would drop application values.
