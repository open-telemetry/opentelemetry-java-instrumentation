---
applyTo: "**/build.gradle.kts,settings.gradle.kts,**/settings.gradle.kts,.github/scripts/instrumentations.sh"
---

# Instrumentation build and test wiring

Apply module-specific rules only to instrumentation projects. Test-task wiring rules also apply
to shared infrastructure and other projects using the same conventions.

- Each instrumentation subproject has an entry in `settings.gradle.kts`. Keep entries alphabetical.
- Each instrumentation subproject has module metadata.
- Each instrumentation subproject uses the appropriate plugin (`otel.javaagent-instrumentation`,
  `otel.library-instrumentation`, or `otel.java-conventions` for testing).
- When an instrumentation subproject defines test variants, wire them into the intended test
  lifecycle.
- Javaagent modules have Muzzle coverage for their supported ranges.
- `.fossa.yml` matches the output of `generateFossaConfiguration`. When adding a module, run
  `./gradlew generateFossaConfiguration`.
- Include supported-library documentation for each instrumentation subproject. Document user-facing
  javaagent settings in a settings table in the module's `javaagent/README.md` or a shared parent
  README. A standalone library instrumentation needs a library README with dependency and usage
  details.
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
- Metadata collection tasks in `.github/scripts/instrumentations.sh` together cover instrumentation
  defaults and supported opt-in modes that change the inventory, without collecting every
  combination of settings or dependency versions. Each listed task must contribute a published
  instrumentation scope or span kind, metric, event, or attribute shape not otherwise collected for
  the same module and `when` profile. Compare actual collected output after analyzer exclusions and
  merging; do not publish test- or application-defined metric names or attribute keys as
  instrumentation-defined inventory. Compare output rather than task names, source sets, agent
  versus library, version, or membership in `check`. Omit duplicate agent/library and
  equivalent-version output. Use
  `TEST_LATEST_DEPS_INSTRUMENTATIONS` when pinned dependencies do not emit required telemetry;
  keep both runs for the same suite and profile only when each contributes required coverage. Use
  `COLIMA_INSTRUMENTATIONS` for its architecture requirements. Shared test conventions forward
  `-PcollectMetadata=true` to test JVMs. When wiring or collected telemetry changes, verify that the
  registered tasks collect the expected telemetry for each profile.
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

- Keep the baseline dependency in `library(...)`, which supplies the compile-only dependency and
  default test runtime. Adding `testLibrary(...)` for a newer version of the same coordinate
  resolves one dependency graph, normally selecting the higher version, rather than testing both.
  `testLibrary(...)` is valid for a deliberately different single runtime or test-only artifact.
  To test two runtimes, leave baseline-compatible tests in `src/test`, put only newer-runtime tests
  in a dedicated `JvmTestSuite`, declare its runtime dependency in that suite, and wire the suites
  into `check`. Do not count direct helper unit tests as real installed-agent coverage.

## Shared project properties

- Use `otelProps` for repository properties it already models, including `testLatestDeps`,
  `denyUnsafe`, `collectMetadata`, `testJavaVersion`, `testJavaVM`, `maxTestRetries`, and
  `enableStrictContext`. Module-local properties not modeled there can use `findProperty(...)`.
  `settings.gradle.kts` cannot use project extensions and reads
  `gradle.startParameter.projectProperties[...]` directly.

- Forward `systemProperty("testLatestDeps", otelProps.testLatestDeps)` only to suites whose tests or
  used shared fixtures read it. `latestDepTestLibrary(...)` controls Gradle dependency resolution
  and does not itself require runtime forwarding.

## Test suites and executions

### Layout and configuration

- Use `JvmTestSuite` for distinct sources or dependency graphs, and execution variants for different
  flags or filters over a suite's existing compiled tests and runtime dependencies. Prefer variants
  over manually copying a suite into another `Test` task. Variants add no default task, compilation,
  or source set. Keep `tasks.test` appropriate for standalone single-test-task projects.

- Use one `testing.suites { ... }` container per build: all registrations first, then collection-level
  `executions(...)` declarations. Keep dependencies, sources, and compilation setup in registrations;
  JVM settings, filters, and variants belong in execution blocks, not nested in `register<JvmTestSuite>`
  or `named<JvmTestSuite>`. Select the built-in suite with `executions("test")`.

- Declare one executions block per suite, counting shared selectors. Use `executions("suiteA", "suiteB")`
  to share identical configuration; unqualified `executions { ... }` applies to every JVM suite,
  including later registrations. Use that scope only intentionally. Do not duplicate shared blocks,
  apply filtered or behavior-specific variants to unrelated suites, or rebuild common settings with
  suite-name checks.

- `configureEach` applies suite-wide settings, even without variants; `configureDefault` applies
  baseline-only settings that variants must not inherit. `register("Suffix")` configures a variant.
  Common configuration precedes default-only or variant-specific configuration.

  ```kotlin
  import io.opentelemetry.instrumentation.gradle.executions
  import io.opentelemetry.instrumentation.gradle.telemetryConfig

  testing.suites {
    register<JvmTestSuite>("integrationTest") {
      dependencies {
        implementation(project())
      }
    }

    executions("test", "integrationTest") {
      configureEach {
        jvmArgs("-Xss2m")
      }
      register("Experimental") {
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

- Keep conditional executions under their compatibility, JDK, and resource gates: an unconditional
  executions call can add otherwise unselected suites to `check`. Apply JDK gates to every execution
  requiring them, using the configured test JVM rather than the build JVM. Keep opt-in smoke-test
  matrices and benchmarks out of `check`.

- Combine mutually selected baseline/latest suites only with equivalent sources/behavior and unchanged
  dependency coverage, using existing version-selection helpers. Keep simultaneously tested runtimes
  and distinct compatibility paths separate.

### Dependencies, classpaths, and naming

- For direct javaagent helper tests in projects applying `otel.javaagent-testing` (including through
  `otel.javaagent-instrumentation`), use `unitTests()` inside `testing.suites` and put tests under
  `src/unitTests/java`. The helper requires the Javaagent testing plugin; ordinary Java and library
  projects use `src/test`. The helper adds `implementation(project())` and wires the suite into `check`.
  The suite's test task and execution variants run without the agent. Keep test-only dependencies
  local and reuse convention-provided dependencies and compiler options, such as testing-common and
  `-parameters`.

- When helper tests need a separate dependency classpath, use `unitTests("nameUnitTests")` in the
  existing `javaagent` module.

- Use fixed versions for third-party dependencies in `unitTests()`. Use the module's baseline unless
  the test requires a different version. Use `baseVersion(...).orLatest(...)` only when the
  latest-dependency run exercises a specific library compatibility path.

- Prefer suite-local dependencies and compilation setup. When configuration/task names are needed,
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

- `register("Suffix")` names a variant after its owning suite plus the suffix; it shares the suite's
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
