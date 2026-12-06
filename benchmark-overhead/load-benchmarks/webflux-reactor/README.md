# WebFlux Reactor propagation comparison

Run five fresh JVMs. The baseline has no agent and app automatic propagation off.
The other four runs use the same revision agent and toggle the app's automatic
propagation and the agent's Reactor instrumentation independently. Compare runs
with the agent attached to isolate the cost of either mechanism.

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
