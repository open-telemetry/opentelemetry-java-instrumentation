# Resilience4j CircuitBreaker Instrumentation

The Resilience4j CircuitBreaker instrumentation for versions 2.0 and higher
emits one `INTERNAL` span for each call made through a supplier returned by
`CircuitBreaker.decorateCheckedSupplier` while there is an active parent span.
This covers `CircuitBreaker.executeCheckedSupplier` and therefore the Spring
Boot `@CircuitBreaker` annotation, which runs the annotated method through it.
The span name is `CircuitBreaker <name>`.

The outcome depends only on whether the decorated call returns or throws. A
call that throws `CallNotPermittedException` before the circuit breaker runs
the protected call was not permitted and is reported as `rejected`. Anything
else is reported as `failure`, including a `CallNotPermittedException` from a
nested or same-named circuit breaker inside the protected call, and an
exception from the configured timestamp function, which runs after permission
is acquired. Both are error spans. A result that the
circuit breaker records as a failure through its `recordResult` predicate still
returns normally and is reported as `success`.

Other decorators, `CompletionStage` and `Future` suppliers, direct
`acquirePermission()` / `tryAcquirePermission()` and completion callbacks, and
the Reactor and RxJava operators do not create spans.

This instrumentation is disabled by default. Enable it by setting
`otel.instrumentation.resilience4j-circuitbreaker.enabled=true`.

## Settings

| System property | Type | Default | Description |
| --- | --- | --- | --- |
| `otel.instrumentation.resilience4j-circuitbreaker.enabled` | Boolean | `false` | Enables the Resilience4j CircuitBreaker instrumentation. |
| `otel.instrumentation.resilience4j-circuitbreaker.experimental-span-attributes` | Boolean | `false` | Enable the capture of experimental span attributes on Resilience4j CircuitBreaker protected-call spans. |

When experimental span attributes are enabled, each CircuitBreaker span records:

- `resilience4j.circuit_breaker.name`
- `resilience4j.circuit_breaker.state`: Resilience4j `CircuitBreaker.State` lowercased, for
  example `closed`, `open`, `half_open`, `disabled`, `forced_open`, or `metrics_only`
- `resilience4j.circuit_breaker.outcome`: `success`, `failure`, or `rejected`
