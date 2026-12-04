# WebFlux Reactor propagation comparison

Run the same revision agent in four fresh JVMs, with agent Reactor instrumentation
and Reactor automatic context propagation toggled independently. The workload
definition in `ReactorLoadBenchmark` gives the run order. Both switch values appear in
each variant name.

Dispatch the manual overhead benchmark workflow with `benchmark=Load benchmark`
and `scenario=webflux-reactor`. Locally, put `revision-agent.jar` in an input
directory and run from `benchmark-overhead` with JDK 25 and Docker:

```shell
./gradlew test --tests io.opentelemetry.OverheadTests \
  -PloadBenchmarkAgentDir=/absolute/path/to/inputs \
  -PloadBenchmarkScenario=webflux-reactor
```

Preflight checks the actual agent operator hook and whether Reactor restores the
request ID in a ThreadLocal after a scheduler hop. A mismatch fails the run
before recording. Load requests also check the seeded owner and that neither
Reactor Context nor the ThreadLocal carries another request's ID. Hook
installation does not establish that OpenTelemetry trace context is propagated.

Find `summary.md` and the per-variant preflight logs and check summaries, CPU
samples, k6 output, and JFR recordings in `build/reports/load-benchmark`.

To check the response validators without starting the app, run from
`benchmark-overhead` with k6 installed:

```shell
k6 run load-benchmarks/webflux-reactor/validation-test.js
```
