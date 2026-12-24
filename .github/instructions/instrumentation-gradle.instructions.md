---
applyTo: "**/build.gradle.kts,settings.gradle.kts,**/settings.gradle.kts,.github/scripts/instrumentations.sh"
---

# Instrumentation build and test wiring

Apply module-specific rules only to instrumentation projects. Test-task wiring rules also apply
to shared infrastructure and other projects using the same conventions.

- Each instrumentation subproject has an `include(...)` entry in `settings.gradle.kts`. Keep these
  entries alphabetical by path segment, comparing runs of digits as numbers.
- Each module discovered by the [instrumentation docs generator](../../instrumentation-docs/readme.md)
  has a `metadata.yaml` alongside its `javaagent` or `library` directory.
- Each instrumentation subproject uses the appropriate plugin (`otel.javaagent-instrumentation`,
  `otel.library-instrumentation`, or `otel.java-conventions` for testing).
- When an instrumentation subproject defines test variants, wire them into the intended test
  lifecycle.
- Javaagent modules have Muzzle coverage for their supported ranges.
- Include supported-library documentation for each instrumentation subproject. Document
  module-specific user-facing javaagent settings in a table in the module's `javaagent/README.md`
  or a shared parent README. For centrally documented settings, explain only module-specific
  behavior users need to know. A standalone library instrumentation needs a library README with
  dependency and usage details.
- Muzzle `pass` blocks need the target group, artifact, version range and inverse assertion
  where an inverse exists. A pass covering all versions has no meaningful inverse. If
  multiple `InstrumentationModule`s share a project, separate their ranges and exclude
  unrelated modules in each pass. Prefer `excludeInstrumentationName(...)` when the name selects
  the intended classes; otherwise use
  `excludeInstrumentationModule(...)` with fully qualified class names. Public enablement names
  need not distinguish compatibility implementations. Muzzle checks referenced symbols, not
  whether a Byte Buddy method matcher will ever match.
  Keep existing inverse checks and skips unless the compatibility contract itself changes;
  skips apply to both the pass range and its inverse.
- The javaagent instrumentation convention plugin supplies `javaagent-bootstrap`; an explicit
  `compileOnly` dependency on it is redundant.
- Every explicitly registered custom `Test` task must set `testClassesDirs` and `classpath`;
  otherwise it can pass without running any tests.
- Include normal verification tasks in `check`, but preserve intentionally opt-in tasks.
- Apply `otel.testcontainers-testing` in projects whose tests use Testcontainers, including through
  shared fixtures; a transitive dependency alone is not enough. The plugin limits all `Test` tasks
  in the project, including container-free suites and variants. Use narrower scheduling only for a
  demonstrated problem, and keep unrelated test settings scoped to the tasks that need them.
- Collect default telemetry the catalog can attribute to the instrumentation and supported
  non-default modes that change its recorded scope or shape. Register representative tasks in
  `.github/scripts/instrumentations.sh`; equivalent suites need not all collect. Shared test
  conventions forward `-PcollectMetadata=true` to test JVMs.
- `metadataConfig` labels output; verify settings are applied separately. Leave it unset for
  instrumentation defaults, regardless of task name or settings on `test`.
  Otherwise include only non-default user-facing settings
  needed to describe this instrumentation's signals, span kinds, attributes, metrics, or events,
  including inherited settings, except for the shared synthetic header capture described below.
  Inspect JVM properties, fixtures, and library builders; split or
  filter collected tasks that mix profiles under one label. Label non-default metric selectors,
  not Java source-set names; document runtime prerequisites separately. For actual JVM-property
  configuration, use flat `key=value` conditions without `-D`. For programmatically configured
  library options, label the actual builder calls, such as
  `AwsSdkTelemetryBuilder.setCaptureExperimentalSpanAttributes(true)`, not test-only flags or
  equivalent javaagent properties that do not configure the library. Separate conditions and
  builder calls with commas, using consistent spelling and ordering for the same mode.
  Omit test setup, unrelated instrumentation settings, and whole-module enablement for default-off
  instrumentation. Include span suppression settings only when they determine this instrumentation's
  telemetry. Missing labels merge optional telemetry into `when: default`.
- For javaagent, plain-library, and library-autoconfigure tests, baseline fixtures may capture
  synthetic HTTP and messaging headers through test-exporter configuration, a library builder, or
  production properties the integration actually reads. This fixture setup does not require empty
  overrides, capture-only flags or variants, or `metadataConfig` conditions.
  Follow the [canonical collection guidance](../../instrumentation-docs/readme.md#telemetry-collection)
  for synthetic capture and profile labels. Test meaningful opt-in telemetry in named variants wired
  into `check`; preserve normal suite coverage.
- Exclude unit tests and regression-only disablement, adapter-fallback, or classpath compatibility
  variants based on their purpose, not their names. A full-suite `testReceiveSpansDisabled` may
  document default telemetry; a suppression-only regression task does not. Keep regression tasks in
  `check`, but omit them from `.github/scripts/instrumentations.sh` and do not give them `metadataConfig`.

## Compatibility ranges and dependency graphs

- Prefer disjoint ranges for mutually exclusive compatibility implementations. Additive or
  higher-subrange behavior whose baseline remains compatible can stay in the same javaagent project,
  with separate `InstrumentationModule` classes and Muzzle passes. A different test matrix, helper
  project, Scala variant, or optional feature alone does not require another javaagent project.
  Incompatible toolchains/plugins and version-specific generated or shaded compile classpaths can
  require a separate javaagent project. Keep newer optional compile-time types in `compileOnly` when
  appropriate.

- Versioned javaagent modules for the same component must load their sibling `:javaagent` modules
  via `testInstrumentation` so tests exercise Muzzle selection together. Compare the component
  prefix before the trailing version, not just the parent directory. `netty-3.8` and `netty-4.1`
  are siblings; `akka-actor-2.3` and `akka-http-10.0` are not. Omit siblings already bundled into
  `javaagent-for-testing` through `baseJavaagentLibs` in `javaagent/build.gradle.kts`.

- Use `library(...)` for the baseline compile-only dependency and default test runtime. Use
  `testLibrary(...)` for test-only dependencies or a deliberately different test runtime.
  Declaring both for the same coordinate selects one version, not two.

- Use `./gradlew reportTestDependencyBaseline` in normal dependency mode to diagnose fixed
  `library(...)` declarations, or prefix the task with a project path. Each declaration needs
  a matching runtime artifact in at least one JVM suite with test sources. Versions with a
  numeric `major.minor.patch` and the same qualifier, if any, can differ in patch. Other versions
  must match exactly. The report skips latest-dependency mode. An incomplete report does not
  establish a gap. Verify supported behavior separately from dependency resolution.

- When testing multiple runtimes, put tests that require a newer runtime or a separate latest-deps
  range in dedicated `JvmTestSuite`s with suite-local runtime dependencies. Keep the remaining
  baseline-compatible tests in `src/test` and wire the suites into `check`.

- Let `test` upgrade in latest-deps mode unless its tests require the baseline runtime. When
  pinning with `latestDepTestLibrary(...)`, preserve latest-version coverage of version-specific
  instrumentation paths and version-gated tests. Do not duplicate configuration variants across
  runtimes unless they exercise dependency-sensitive behavior.

## Shared project properties

- Use `otelProps` for repository properties it already models, including `testLatestDeps`,
  `denyUnsafe`, `collectMetadata`, `testJavaVersion`, `testJavaVM`, `maxTestRetries`, and
  `enableStrictContext`. Module-local properties not modeled there can use `findProperty(...)`.
  `settings.gradle.kts` cannot use project extensions and reads Gradle properties directly.

## Test suites and executions

### Layout and configuration

- Use `JvmTestSuite` for distinct sources or compile dependencies of tests run by Gradle `Test`
  tasks, and execution variants to run a suite's compiled tests with different flags, filters, or
  runtime classpaths. Prefer variants over manually copying a suite into another `Test` task,
  unless the task must remain outside `check`. Variants add no default task, compilation, or
  source set.

- Prefer grouping test sources, dependencies, and compilation setup by suite in
  `testing.suites { ... }`. For the built-in `test` suite, use direct configuration when a suite
  block would only add nesting or separate related configuration.

- Prefer grouping JVM settings, filters, and variants in a separate `testing.executions { ... }`
  block. Use `suite("test")` to select only the built-in suite. For the built-in `test` task,
  use `tasks.test` directly when an execution block would only add nesting or separate related
  configuration, even if the project has other suites.

- Use `allSuites` when settings or variants should apply to every JVM suite, including later
  registrations. Use named selectors such as `suites("suiteA", "suiteB")` for
  subsets or when a future unrelated suite should not inherit the settings, filters, or variants.
  Add an overlapping named selector for subset-specific configuration rather than checking suite
  names inside a shared block.

- `allExecutions` applies to the default execution and every variant. `defaultExecution` applies
  only to the existing test task. `execution("Suffix")` adds a variant. Shared settings apply
  once per task, in declaration order.

  ```kotlin
  import io.opentelemetry.instrumentation.gradle.executions
  import io.opentelemetry.instrumentation.gradle.telemetryConfig

  testing.suites {
    register<JvmTestSuite>("integrationTest") {
      dependencies {
        implementation(project())
      }
    }
  }

  testing.executions {
    suites("test", "integrationTest") {
      allExecutions {
        jvmArgs("-Xss2m")
      }
      execution("Experimental") {
        telemetryConfig("otel.instrumentation.example.experimental-span-attributes", "true")
      }
    }
  }

  tasks.check {
    dependsOn(testing.suites)
  }
  ```

- Scope JVM opens, JDK/`denyUnsafe` gates, agent setup, inputs, and argument providers to their consumers.
  Keep genuinely cross-suite `tasks.withType<Test>().configureEach` settings shared.

- `telemetryConfig` sets a production JVM property and composes its `metadataConfig` profile.
  Do not use it for test-only switches selecting library builder options.

### Lifecycle and coverage

- Gradle wires built-in `test` into `check`, but not custom suite registrations. Execution configuration
  adds its suite's default and variants when that suite is realized; applying the plugin or declaring a
  lazy selector is not sufficient. The `unitTests()` helper registers its suite and wires it into
  `check` without selecting unrelated suites; it needs no extra lifecycle wiring. Prefer unconditional
  `check { dependsOn(testing.suites) }` when all suites belong in `check`, including latest-dependency
  builds. Retain dependencies needed to realize and include suites; extra wiring is unnecessary when
  they are already reliably included.
  Wire standalone `Test` tasks separately.

- Keep conditional selectors or executions under their compatibility, JDK, and resource gates:
  an unconditional selector can add otherwise unselected suites to `check`. Check run/skip decisions
  against the default test JVM in both dependency modes and the CI JDK matrix for baseline
  dependencies. Account for project and suite version caps. Do not add gates solely to support
  explicit `testJavaVersion` overrides with `testLatestDeps=true`.

- Test gates must preserve prior disablement (for example, from `-PskipTests=true`). Apply each
  shared condition to every test execution and test-specific prerequisite that needs it instead of
  copying another task's `enabled` value.

- Combine mutually selected baseline/latest suites only with equivalent sources/behavior and unchanged
  dependency coverage, using existing version-selection helpers. Keep simultaneously tested runtimes
  and distinct compatibility paths separate.

### Dependencies, classpaths, and naming

- Prefer direct helper tests in the project that defines the helper. Keep version-specific tests
  in a consumer project when it already provides the required test classpath and moving them
  would require a separate suite. Ordinary Java and library projects normally use `src/test`.

- In projects applying `otel.javaagent-testing` directly or through `otel.javaagent-instrumentation`,
  run direct helper tests without the agent. Use `unitTests()` inside `testing.suites` and put
  the tests under `src/unitTests/java` when using the default unit test suite.

- Reuse convention-provided dependencies and compiler options, such as `testing-common` and
  `-parameters`, instead of declaring them again.

- When a `javaagent` project needs a separate suite for direct helper tests with a distinct
  dependency classpath, use `unitTests("nameUnitTests")` in that project.

- Use fixed versions for third-party dependencies in `unitTests()`. Use the module's baseline unless
  the test requires a different version. Use `baseVersion(...).orLatest(...)` only when the
  latest-dependency run exercises a specific library compatibility path.

- Within a suite declaration, when configuration or task names are needed,
  use `sources.implementationConfigurationName`, `sources.runtimeOnlyConfigurationName`, and
  `sources.compileJavaTaskName`.

- Fixture outputs, dependency inheritance, compiler releases, and packaging stay intact. Required
  compilation and task ordering comes from source-set outputs or explicit dependencies. Before
  removing an explicit dependency, verify that source-set outputs preserve the ordering.
  Disabling newer-JVM tests does not remove compilation requirements.

- Preserve multi-release sources, sources JAR entries, and manifests.

- Use full suite output, including resources, in custom runtime classpaths. Preserve pinned/shaded
  dependencies and lazy resolution; create dependency configurations outside lazy task actions.

- Preserve artifact inputs/normalizers and JVM argument providers. For necessary legacy JVM-setting
  copies, use `setJvmArgs` and `setSystemProperties`, not `JavaForkOptions.copyTo`, which evaluates
  providers and can duplicate the javaagent or lose input tracking.

- `execution("Suffix")` names a variant after its owning suite plus the suffix; it shares the suite's
  source directory. Version-suite names describe the runtime tested. A suite rename needs a reason
  other than normalizing its version separator. No API exists solely to preserve inconsistent
  internal task names. When renaming a suite or variant, update its task and source callers and
  metadata-collection references together.

- Prefer the DSL to manual suite-to-task maps and unnecessary helpers; retain useful suffix/version
  maps and deterministic discovered-class loops.

### Test execution and scheduling

- Default and variant tasks participate in the intended `check` graph, including when suites are
  explicitly realized. Verify their configuration and wiring in the relevant baseline,
  latest-dependency, and JDK modes. Default-only exclusions do not apply to variants, and tasks
  fail when no tests run if configured to do so. When task filters apply, run the affected tasks
  to verify discovery and execution.

- Locks, build services, and environment setup reflect current framework initialization and
  concurrent-test requirements, including shared-workspace and Testcontainers constraints.
  Before removing them, check current initialization and concurrent-test behavior. Old comments
  alone do not establish that they are needed.
