---
applyTo: "**/*.java,**/*.kt,**/*.scala,**/build.gradle.kts"
---

# Instrumentation test modes

Apply these rules when tests exercise configuration-dependent behavior or test-task wiring
selects such behavior.

- Do not create variants for features the tests do not exercise.

## Experimental and semconv coverage

- Exercise experimental features and telemetry, including experimental metrics, in both default-off
  and flag-on JVMs. Keep the flag off the default test task and use `testExperimental` or an existing
  equivalent variant for flag-on assertions. Wire variants into `check` or CI; an existing wired
  variant covering the mode is enough.

- For a feature with distinct emission modes, keep DEFAULT coverage in the default JVM and configure
  PREVIEW explicitly in another JVM. Cover DEFAULT-only, PREVIEW-only, and combined emission only
  where supported. Do not assume a combined selector or a particular property exists. Preserve
  meaningful mixed variants and supported configuration-compatibility coverage without duplicating
  equivalent combinations.

- DEFAULT telemetry covered by `VERSIONING.md` remains compatible until the next major version,
  subject to the changes that policy permits. PREVIEW is provisional. These labels do not establish
  formal semconv stability or extend guarantees to alpha artifacts.

- Use the feature's actual supported configuration. For selectable stable conventions, the property
  is `otel.semconv-stability.opt-in=<domain>`; preview conventions use
  `otel.semconv-stability.preview=<domain>`. `<domain>` is a placeholder for a supported selector,
  not a literal value. Unknown selectors do not change the mode. Domains can be comma-separated.
  A domain with one fixed convention needs no selection variant.

  For example, RPC supports these preview selections:

  | Selection | Old attributes | Preview attributes |
  | --- | --- | --- |
  | Unset | Yes | No |
  | `rpc` | No | Yes |
  | `rpc/dup` | Yes | Yes |

  RPC needs combined-mode coverage; service-peer's default and preview modes are sufficient.
  RPC/service-peer legacy `opt-in` values, including `/dup`, remain supported and combine with
  preview values, so preserve focused compatibility tests. These domain-specific contracts do not
  make combined-mode tests mandatory for other features.

- Scope variants to the suites exercising the behavior and preserve their common JVM settings.
  Names such as `testStableSemconv`, `testPreviewSemconv`, and `testBothSemconv` describe conventional
  variants, not required tasks in every module. Representative telemetry-producing variants collect
  metadata; compatibility-only and disablement regressions need not collect.

## Shared mode accessors

- Prefer static imports of existing shared accessors to repeated property reads:

  | Mode | Accessor |
  | --- | --- |
  | Latest dependencies | `TestLatestDeps.testLatestDeps()` |
  | Selectable stable semconv | Domain `emitOld*Semconv()` / `emitStable*Semconv()` |
  | Preview semconv | Domain `emitOld*Semconv()` / `emitPreview*Semconv()` |

  Semconv accessors live in `io.opentelemetry.instrumentation.api.internal.SemconvStability`.
  Examples include `emitOldRpcSemconv()` and `emitPreviewRpcSemconv()`.
  A module-specific experimental flag can use a per-class `EXPERIMENTAL_ATTRIBUTES` constant,
  or a more specific name when several flags coexist.

## Builder-controlled library options

- Plain-library fixtures configure builder options through the library API, not a javaagent
  property that production library code never reads. Use an explicitly test-only switch to select
  the fixture's builder option. Use production properties in library-autoconfigure and other
  integrations that actually read them.

  For example, suite-owned executions bind the variant to its source suite and wire it into `check`:

  ```kotlin
  import io.opentelemetry.instrumentation.gradle.executions

  testing.suites {
    executions("test") {
      register("ExperimentalAttributes") {
        systemProperty("test.captureExperimentalSpanAttributes", "true")
        systemProperty(
          "metadataConfig",
          "AwsSdkTelemetryBuilder.setCaptureExperimentalSpanAttributes(true)",
        )
      }
    }
  }
  ```

- In tests shared between agent and plain-library fixtures, resolve the configuration source through
  an instance method on the shared base. Reuse an existing fixture-kind check if available;
  otherwise check the test extension type:

  ```java
  protected boolean captureExperimentalSpanAttributes() {
    return testing() instanceof AgentInstrumentationExtension
        ? EXPERIMENTAL_ATTRIBUTES
        : Boolean.getBoolean("test.captureExperimentalSpanAttributes");
  }
  ```

  Use that method for builder setup and expectations. A library-autoconfigure fixture can override
  it to read its real production setting; preserve intentional regression overrides. Do not cache a
  fixture-dependent result in a shared static field. Test-only switches do not belong in metadata
  labels; label actual builder calls.

## Expected values

- Assert invariant keys and values directly. Keep short mode-dependent expected values inline.
  `null` means the attribute must be absent:

  ```java
  span.hasAttributesSatisfyingExactly(
      equalTo(RPC_GRPC_STATUS_CODE, emitOldRpcSemconv() ? (long) Status.Code.OK.value() : null),
      equalTo(RPC_RESPONSE_STATUS_CODE, emitPreviewRpcSemconv() ? Status.Code.OK.name() : null));
  ```

  Both accessors are true in supported duplicate mode. For mutually exclusive values, use a single
  conditional, such as `span.hasName(testLatestDeps() ? "GET" : "HTTP GET")`.

- Put a conditional around the narrowest changing value or predicate, not whole assertion chains.
  When a span or event exists only in one mode, assert it and its attributes in that branch; keep a
  `hasTotalAttributeCount(0)` branch for a mode that emits no attributes. Conditionally add to a
  `List<AttributeAssertion>` only to select several related keys together;
  `hasAttributesSatisfyingExactly(...)` still rejects emitted keys the list omits. Do not
  introduce `spanName(...)`, `modeValue(...)`, or `expectedNamespace()` solely to choose short
  expected values. Existing appropriate shared mode utilities and helpers doing genuinely
  nontrivial derivation remain valid. Nested ternaries may remain inline in attribute-assertion
  expected values; other test code follows normal Java rules.

- Keep the conventional `experimental(value)` helper. Its meaning is specifically "value when
  experimental attributes are enabled, otherwise absent":

  ```java
  private static <T> T experimental(T value) {
    return EXPERIMENTAL_ATTRIBUTES ? value : null;
  }
  ```

## Default instrumentation enablement

- Verify module-specific default enablement by exercising the same representative library operation
  through the installed agent in enabled and disabled JVMs. Assert that only the enabled run emits
  the telemetry under test. Do not substitute direct `defaultEnabled()` calls, configuration mocks,
  or installation-internal assertions.

  This tests actual default behavior, not generic enablement selectors. It does not justify
  per-instrumentation alias, precedence, rename, or flat/YAML selector matrices.

- Run an existing test of the operation, or a dedicated `DefaultDisabledTest` if needed, under
  normal `test` and a filtered `testDefaultDisabled`. The enabled run under normal `test` is a
  positive control: it confirms the same operation can emit the expected telemetry before the
  default-disabled variant checks for its absence. Select expectations with a test-only startup
  property, not the setting under test. For default-off behavior, retain the explicit opt-in in
  the enabled run and omit it from `testDefaultDisabled`. Set
  `systemProperty("collectMetadata", false)` on `testDefaultDisabled` to keep collection off even
  with `-PcollectMetadata=true`.

- For trace checks, wrap the operation in a parent span using `runWithSpan(...)`. If the helper
  cannot run on the test classpath or depends on the instrumentation being toggled, use an
  independently enabled source such as `@WithSpan`. Wait for asynchronous operation completion
  inside the parent scope. When checking for added spans, await the exact completed trace in
  disabled mode, for example:

  ```java
  testing.waitAndAssertTraces(
      trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("parent")));
  ```

  An immediate `spans().isEmpty()` can pass before export. The completed parent is a synchronization
  signal only when the operation has finished; otherwise it can export before a late child.
  Span names and exact counts suffice for added spans; assert the actual attributes when
  enablement adds attributes to an existing span. Keep existing detailed behavior assertions.

## Feature-gated optional telemetry

- For opt-in telemetry within an otherwise enabled instrumentation, keep the feature setting absent
  from normal `test` and run focused default-off assertions there. If the rest of the suite assumes
  the opt-in, filter the default execution to the absence tests. Keep any test-only expectation
  switch independent of the production setting.

- Register a named execution for the opt-in, such as `testControllerTelemetry` or
  `testUserAttributes`. Run the same representative operation in both executions: normal `test`
  verifies telemetry is absent by default, while the named execution is its positive control and
  verifies the telemetry appears with the opt-in. Preserve all relevant coverage, including distinct
  Servlet and WebFlux paths.

- Keep the opt-in and its metadata profile on the named execution, and point telemetry collection at
  that task. Disable metadata collection on the focused default-off execution, even when
  `-PcollectMetadata=true`. Do not replace the feature opt-in with blanket instrumentation
  enablement. Both executions must remain wired into `check`.
