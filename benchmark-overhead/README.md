# Overhead tests

- [Process](#process)
- [What do we measure?](#what-do-we-measure)
- [Config](#config)
- [Agents](#agents)
- [Automation](#automation)
- [Setup and Usage](#setup-and-usage)
- [Visualization](#visualization)
- [Ordinary agent startup benchmark](#ordinary-agent-startup-benchmark)
- [JDK 25 AOT startup comparison](#jdk-25-aot-startup-comparison)

This directory will contain tools and utilities
that help us to measure the performance overhead introduced by
the agent and to measure how this overhead changes over time.

The overhead tests here should be considered a "macro" benchmark. They serve to measure high-level
overhead as perceived by the operator of a "typical" application. The Petclinic workload uses
Spring Petclinic REST 4.0.2 (Spring Boot 4.1.2), Eclipse Temurin JDK 25.0.5.1 and PostgreSQL 18.7.

## Process

There is one dynamic test here called [OverheadTests](https://github.com/open-telemetry/opentelemetry-java-instrumentation/blob/main/benchmark-overhead/src/test/java/io/opentelemetry/OverheadTests.java).
The `@TestFactory` method creates a test pass for each of the [defined configurations](https://github.com/open-telemetry/opentelemetry-java-instrumentation/blob/main/benchmark-overhead/src/test/java/io/opentelemetry/config/Configs.java).
Before the tests run, a single collector instance is started. Each test pass has one or more agents configured and those are tested in series.
For each agent defined in a configuration, the test runner (using [testcontainers](https://www.testcontainers.org/)) will:

1. create a fresh postgres instance and populate it with initial data.
2. create a fresh instance of [spring-petclinic-rest](https://github.com/spring-petclinic/spring-petclinic-rest) instrumented with the specified agent
3. measure the time until the petclinic app is marked "healthy" and then write it to a file.
4. if configured, perform a warmup phase. During the warmup phase, a bit of traffic is generated in order to get the application into a steady state (primarily helping facilitate jit compilations). Currently, we use a 30 second warmup time.
5. start a JFR recording by running `jcmd` inside the petclinic container
6. run the [k6 test script](https://github.com/open-telemetry/opentelemetry-java-instrumentation/blob/main/benchmark-overhead/k6/basic.js) with the configured number of iterations through the file and the configured number of concurrent virtual users (VUs).
7. after k6 completes, petclinic is shut down
8. after petclinic is shut down, postgres is shut down

And this repeats for every agent configured in each test configuration.

After all the tests are complete, the results are collected under `results/petclinic-v2/<configuration>` as CSV and summary text files. This is a separate series from the historical `results/<configuration>` files, which used a different Petclinic, JDK and database stack and are not directly comparable.

## What do we measure?

For each test pass, we record the following metrics in order to compare agents and determine
relative overhead.

| metric name              | units  | description                                                                  |
| ------------------------ | ------ | ---------------------------------------------------------------------------- |
| Startup time             | ms     | How long it takes for the spring app to report "healthy"                     |
| Total allocated mem      | bytes  | Across the life of the application                                           |
| Heap (min)               | bytes  | Smallest observed heap size                                                  |
| Heap (max)               | bytes  | Largest observed heap size                                                   |
| Thread switch rate       | # / s  | Max observed thread context switch rate                                      |
| GC time                  | ms     | Total amount of time spent paused for garbage collection                     |
| Request mean             | ms     | Average time to handle a single web request (measured at the caller)         |
| Request p95              | ms     | 95th percentile time to handle a single web request (measured at the caller) |
| Iteration mean           | ms     | average time to do a single pass through the k6 test script                  |
| Iteration p95            | ms     | 95th percentile time to do a single pass through the k6 test script          |
| Peak threads             | #      | Highest number of running threads in the VM, including agent threads         |
| Network read mean        | bits/s | Average network read rate                                                    |
| Network write mean       | bits/s | Average network write rate                                                   |
| Average JVM user CPU     | %      | Average observed user CPU (range 0.0-1.0)                                    |
| Max JVM user CPU         | %      | Max observed user CPU used (range 0.0-1.0)                                   |
| Average machine tot. CPU | %      | Average percentage of machine CPU used (range 0.0-1.0)                       |
| Total GC pause nanos     | ns     | JVM time spent paused due to GC                                              |
| Run duration ms          | ms     | Duration of the test run, in ms                                              |

## Config

Each config contains the following:

- name
- description
- list of agents (see below)
- maxRequestRate (optional, used to throttle traffic)
- concurrentConnections (number of concurrent virtual users [VUs])
- totalIterations - the number of passes to make through the k6 test script
- warmupSeconds - how long to wait before starting conducting measurements

Currently, we test:

- no agent versus latest released agent
- no agent versus latest snapshot
- latest release vs. latest snapshot

Additional configurations can be created by submitting a PR against the `Configs` class.

### Agents

An agent is defined in code as a name, description, and optional URL. New agents may be defined
by creating new instances of the `Agent` class. The `AgentResolver` is used to download
the relevant agent jar for an `Agent` definition.

## Automation

The tests are run nightly via github actions. The results are collected and appended to
a CSV file, which is published to the `gh-pages` branch in the versioned results directory.

## Setup and Usage

The tests require docker to be running. Simply run `OverheadTests` in your IDE.

Alternatively, you can run the tests from
the command line with gradle:

```
cd benchmark-overhead
./gradlew test

```

To check the k6 name generator without starting Petclinic or PostgreSQL, run
`k6 run --iterations 1 k6-tests/names-test.js` from `benchmark-overhead` with k6 installed.

## Visualization

None yet. Help wanted! Our goal is to have the results and a rich UI running in the
`gh-pages` branch similar to [earlier tools](https://breedx-splk.github.io/iguanodon/web/).
Please help us make this happen.

## Manual load benchmark

Dispatch `overhead-benchmark-daily.yml` on a trusted upstream branch containing
the revision to measure. Select `Load benchmark` and enter the scenario directory
name, for example `petclinic` or `webflux`. The `Petclinic on bare metal` and
`WebFlux on bare metal` choices run those same scenarios. Manual runs do not
update the nightly Petclinic CSVs.

Each iteration sends one GET request and checks the response against the same
seeded PostgreSQL owner. Petclinic uses `/petclinic/api/owners/1`. The Spring
WebFlux fixture uses `/owners/1` and reads PostgreSQL through R2DBC.
The benchmark offers 600 requests/s for 60 seconds of warmup and 120 seconds of
measurement for each of three variants: no agent, the latest release, and the
agent built from the dispatched revision.
The benchmark fails if a response is incorrect or k6 drops iterations. It does
not lower the rate to compensate.

Request p95 and completed throughput include only responses completed in the
120-second measurement window; the report shows these in-window completions and
their measured rate alongside the offered rate. Full-run request, iteration,
response-check, error, and dropped-iteration counts—including responses
completed during graceful stop—are used for validation. Errors or dropped
iterations fail the run. JVM CPU is measured on the runner over the same
measurement window using the k6 scenario start time. The artifact includes the
measured commit, release tag, raw k6 metrics and summaries, CPU samples, and
JFR recordings in `build/reports/load-benchmark`.

### Add and run a scenario

1. Add `benchmark-overhead/scenarios/<id>/scenario.properties` with `name` for
   the report heading and `app` for the directory name under `apps/`. IDs start
   with a lowercase ASCII letter and contain only lowercase letters, digits and
   hyphens.

2. Add `load.js` beside it. Re-export `options` and `handleSummary` from
   `../../k6/fixed-rate.js`. In the default function call
   `runIteration(request, isValid)`, where `request` issues exactly one HTTP
   request and returns its k6 response, and `isValid(response)` checks that
   response. Both scripts can read `__ENV.BENCHMARK_BASE_URL` and
   `__ENV.BENCHMARK_VARIANT`.

3. Reuse an app or add `apps/<id>/app.properties`. Set `jar` to a JAR basename,
   `port` to the HTTP port, and `ready` to a path that returns 200 when the app
   can serve requests. If the directory contains a standalone Gradle build with
   `settings.gradle.kts`, its `assemble` task must produce `build/libs/<jar>`.
   Otherwise the JDK image must already contain `/app/<jar>`. The default image
   is the same JDK image used for Petclinic. To use another image, set `image`
   and make sure it runs the supplied `java` command as PID 1 and has `jcmd`.
   Set app environment variables with `env.<key>`. Set
   `dependency=petclinic-postgres` if the app needs the seeded owner database.

4. Dispatch with `benchmark=Load benchmark` and `scenario=<id>`, or run from
   `benchmark-overhead` on a Linux host with Java 25 and local Docker:

   ```sh
   ./gradlew test --tests io.opentelemetry.OverheadTests \
     -PloadBenchmarkAgentDir=/path/to/agents -PloadBenchmarkScenario=<id>
   ```

Place `revision-agent.jar` and `release-agent.jar` in the agent directory for
the default `none,latest,revision` comparison. To use a different matrix, set
`variants` to a comma-separated list in run order. Each listed variant needs
`variant.<name>.agent` set to `none`, `latest`, or `revision`. A local matrix
using only `revision` needs only `revision-agent.jar`. For example:

```properties
variants=control,enabled
variant.control.agent=revision
variant.enabled.agent=revision
variant.enabled.jvm.example.enabled=true
variant.enabled.env.EXAMPLE_MODE=on
variant.enabled.k6.EXPECT_ENABLED=true
```

Variant names follow the same rules as scenario IDs. `jvm` sets a JVM system
property, `env` overrides or adds an app environment variable, and `k6` sets a
variable for that variant's load and preflight scripts. `BENCHMARK_` k6 variables
are reserved by the runner. Do not put secrets in these files.

An optional `preflight.js` runs once per variant after readiness and before
recording or load. Supply a default function that calls k6 `check`; at least
one check must pass and none may fail. Use `variant.<name>.preflight=<file>.js`
to select a different local script for one variant. Probe logs and check
summaries are included with the measurements.

## Ordinary agent startup benchmark

The opt-in `agentStartupBenchmark` task compares ordinary `-javaagent` launches
of the small Spring smoke application (the default) or Petclinic REST with a no-agent control. Supply an optional
baseline agent JAR to compare agent-added overhead before and after a change.
The smoke workload reuses the pinned JDK 25 image from the AOT benchmark, without AOT or
bootstrap-classpath preloading. Instrumentation and the SDK remain active when
an agent is present; all exporters are `none`.

Use JDK 25 and Docker with Linux containers. Each application container has a
two-CPU quota, a 1 GiB memory limit, and `-Xmx512m`. Do not build artifacts or run
other benchmarks during measurement.

Build the agent and the smoke application's startup fixture, then run the
standalone benchmark with its exact local JAR:

```sh
./gradlew :javaagent:shadowJar :smoke-tests:images:spring-boot:classes
cd benchmark-overhead
./gradlew agentStartupBenchmark \
  -PstartupBenchmarkAgentJar=/absolute/path/to/opentelemetry-javaagent-VERSION.jar \
  -PstartupBenchmarkFixtureClass=/absolute/path/to/WebController.class
```

The workflow also packages the recorder JAR with the agent and fixture so a
measurement-only rerun reuses the same built inputs.

For Petclinic, build the annotation library and select the workload. The workflow also
builds the Java 17 helper JAR against Spring MVC 7.1.0; Boot 4.1.2 discovers its
advice through the `PropertiesLauncher` classpath. The helper is benchmark-only and
does not bundle Spring:

```sh
./gradlew :javaagent:shadowJar :instrumentation-annotations:jar -PremoveJarVersionNumbers=true
cd benchmark-overhead
./gradlew agentStartupBenchmark \
  -PstartupBenchmarkWorkload=petclinic \
  -PstartupBenchmarkAgentJar=/absolute/path/to/opentelemetry-javaagent.jar \
  -PstartupBenchmarkAnnotationsJar=/absolute/path/to/opentelemetry-instrumentation-annotations-VERSION.jar
```

The benchmark task builds `petclinic-startup-helper.jar` automatically for this workload.
Petclinic uses the pinned `petclinic-rest-base:20261122233729` image and PostgreSQL 18.7 image, both pinned by digest in the harness. It starts and seeds PostgreSQL before the measured launches, sets owner 1's first name to `StartupBenchmark`, uses the `postgres,spring-data-jpa` profiles, disables application SQL initialization, and checks `/petclinic/api/owners/1` for that record. The benchmark-only response advice adds uptime and JVM version headers only to that GET response and leaves its body unchanged. The same read-only database, annotations JAR, and helper JAR are used for every configuration; no inherited spans are added. The database and application containers are removed after the run, including on failure.

To compare two agents, also pass
`-PstartupBenchmarkBaselineAgentJar=/absolute/path/to/baseline-agent.jar`.
Record their revisions with `-PstartupBenchmarkRevision` and
`-PstartupBenchmarkBaselineRevision`. The no-agent control uses the same image,
fixture, classpath, heap, and resource limits, but omits `-javaagent`.

Defaults are two discarded fresh-process starts and twenty measured starts per
configuration. Configurations run serially, rotating their order each round.
Set `-PstartupBenchmarkWarmups=0 -PstartupBenchmarkSamples=1` for a short
functional run, not a performance conclusion.

For both workloads, the metric is **JVM uptime sampled inside the application while
producing the first successful readiness response**: `/greeting` with body `Hi!`
for smoke, or the PostgreSQL-validated seeded owner from
`GET /petclinic/api/owners/1` for Petclinic. The Petclinic-only response advice runs
after the controller returns and before Spring writes the response body. The common
metric includes JVM startup, agent `premain()`, and application/request work before
sampling; it excludes container setup, database provisioning, and return network
transit. Probe polling cadence can affect when the successful request reaches the
application. The uptime header has millisecond resolution. Failed starts abort the
benchmark and retain diagnostics; measured starts are not retried or filtered as
outliers.

Agent-added startup overhead is the agent's median minus the no-agent median.
When a baseline agent is supplied, the report also shows the absolute reduction
and its percentage of baseline agent-added overhead. These are differences of
configuration medians, not medians of paired per-round differences.

Results under `build/reports/agent-startup/<run-id>/` include raw observations,
host load averages, agent hash and version, the selected source revision, exact
JVM command, image/JDK identity, and the startup-to-readiness timing distribution.

One separate untimed launch per agent records a startup JFR file and
execution-sample summary. A diagnostic-only recorder agent starts JFR before OpenTelemetry's
`premain()`; the JVM's `-XX:StartFlightRecording` option starts too late to
capture agent initialization. This launch is excluded from timing results.
These are fresh JVMs with warm image/filesystem caches, not cold-machine starts
or throughput measurements.

Manually dispatch `agent-startup-benchmark.yml` on the branch or tag to measure.
For example, run `gh workflow run agent-startup-benchmark.yml --ref my-startup-change`.
Pass `-f baseline-ref=<revision-on-main>` to also build and measure a baseline
agent in the same run. Pass `-f workload=petclinic` to select Petclinic; the
default is `smoke`. The measurement job allows 90 minutes for Petclinic and
45 minutes for smoke, including the optional baseline and JFR capture.
The workflow rejects baseline revisions that are not reachable from upstream
`main` before executing their build.
The selected revision must contain the workflow and benchmark.
Dispatch requires
repository write access; only run trusted code, since it executes on a shared host.

The workflow builds the selected agent, any baseline agent, and the startup
fixture on a standard hosted runner. It packages them with the harness from the
selected revision as one artifact.
It unpacks the inputs under `RUNNER_TEMP`, without checking out sources on the
bare-metal host, and measures serially on
`oracle-bare-metal-64cpu-1024gb-x86-64-ubuntu-24` without repository credentials,
and uploads source identity, host information, complete reports, and profiles
as workflow artifacts. The benchmark copies its files into each application
container and relies on Testcontainers to clean up those containers; workflow
cleanup removes only the attempt's files. It does not prune Docker or tune the
shared host. This is opt-in tooling, not required PR CI, a scheduled benchmark,
or a performance threshold gate.

Rerun only the `benchmark` job to repeat measurements with the same built inputs.
Each attempt uploads a separate `agent-startup-results-<attempt>` artifact,
retaining the earlier observations.

## JDK 25 AOT startup comparison

The opt-in `aotStartupBenchmark` task compares the existing small Spring smoke application on HotSpot JDK 25 in four configurations: normal and AOT, each with and without the Java agent. It does not run in ordinary tests or the nightly overhead workflow, and has no performance pass/fail thresholds.

Use JDK 21 or newer for Gradle and Docker with Linux containers. The benchmark uses a pinned JDK 25 Spring smoke image, two container CPUs, a 1 GiB container memory limit, and `-Xmx512m`. Run it on an otherwise idle machine.

Build the current agent from the repository root:

```sh
./gradlew :javaagent:shadowJar
```

Then run the standalone benchmark, passing the exact local agent JAR:

```sh
cd benchmark-overhead
./gradlew aotStartupBenchmark \
  -PaotBenchmarkAgentJar=/absolute/path/to/opentelemetry-javaagent-VERSION.jar
```

On Windows, use `.\gradlew.bat` and a quoted Windows path:

```powershell
Set-Location benchmark-overhead
.\gradlew.bat aotStartupBenchmark "-PaotBenchmarkAgentJar=C:\path\to\opentelemetry-javaagent-VERSION.jar"
```

Each invocation collects fresh observations even when compiled classes are up to date. Defaults are two discarded starts and twenty measured starts per variant. For a short functional run, add `-PaotBenchmarkWarmups=0 -PaotBenchmarkSamples=1`. Both options count fresh JVM starts, not warmup within a running JVM.

The benchmark creates separate no-agent and agent-compatible caches without an active agent. It packages the image's exploded classes and resources into a JAR once so all four configurations use the same flat class path. Cache preparation, diagnostic preflight, and image pulls are outside the measurements. Images without the expected flat layout are rejected rather than silently benchmarking a cache of only JDK classes.

Within each pair, only AOT options differ. Both agent configurations preload the agent JAR on the bootstrap class path and add `java.instrument`; the no-agent configurations do neither. The normal agent configuration is therefore the AOT-compatible recipe without a cache, not an ordinary `-javaagent`-only launch. Field injection uses its enabled default. Instrumentation remains active, but traces, metrics, and logs exporters are all `none`; this measures neither telemetry delivery nor collector overhead.

Every AOT sample requires cache use. Separate untimed runs confirm AOT-linked classes, archived application-class loading, and agent transformation. Timed runs omit agent debug, class-load and instrumentation tracing, and expensive cache verification.

Starts run serially in rotating order. Every sample must return HTTP 200 and `Hi!` from `/greeting`; a failure aborts the benchmark and retains diagnostics without producing a comparison. Samples are not retried or filtered as outliers.

Results are written to `build/reports/aot-startup/<run-id>/`:

- `samples.csv` contains discarded and measured observations.
- `metadata.properties` records exact commands, image/JDK identity, agent hash/version, repository state, resource limits, sample counts, and cache preparation costs.
- `summary.md` compares medians and interquartile ranges and calculates absolute and percentage AOT reductions within each pair.
- `startup.svg` is a presentation-ready grouped chart with a shared zero-based axis and interquartile ranges.
- Preparation, preflight, and per-sample logs accompany the report.

The primary metric is **JVM uptime at Spring startup completion**, from Spring's `JVM running for` log field. It includes `premain()` and work before Spring's own timer starts. It is not an isolated agent-installation measurement or an exact OS-process lifetime. Spring initialization and container-to-HTTP time are secondary metrics; the latter includes Docker and harness overhead.

These are fresh-process starts with warmed filesystem/image caches, not cold-machine starts. Results apply to this small Spring workload and the recorded environment. They do not establish throughput, JIT warmup, or the benefit for larger services. Read both seconds saved and percentage reduction: a smaller relative benefit with an agent does not necessarily mean less absolute time saved.

To exercise only the parser, configuration, statistics, and report tests without Docker:

```sh
./gradlew test --tests 'io.opentelemetry.startup.*Test'
```
