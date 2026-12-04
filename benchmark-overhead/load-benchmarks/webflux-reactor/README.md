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

The app reads an owner from the shared Petclinic Postgres fixture. It seeds
Reactor Context and crosses a scheduler boundary when serving `/reactor/owner`.
The shared k6 script checks for HTTP 200 before recording and during timed load.

Find `summary.md` and the per-variant preflight logs, timed-load check summaries,
CPU samples, k6 output, and JFR recordings in `build/reports/load-benchmark`.
