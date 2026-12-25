---
applyTo: "**/*.java,**/*.kt,**/*.scala"
---

# Java, Kotlin, and Scala tests

Apply behavior-coverage rules to supported production behavior.
The remaining sections apply to test code and shared testing modules.

## Behavior coverage

- Cover instrumentation behavior primarily through integration tests using normal library APIs,
  real services where relevant, and emitted-telemetry assertions. For javaagent instrumentation,
  use the installed agent against the required library versions to verify transformation and
  compatibility.
- Keep library and javaagent instrumentation tests separate. Do not activate both for the same
  library in one JVM. Cross-process tests may use different forms in different processes to verify
  context propagation.
- Dedicated edge-case tests reproduce a reported problem, exercise realistic library usage, or
  protect nontrivial logic that is hard to verify by inspection. The more artificial the setup,
  the stronger the justification needed. For example, showing that a sequence of direct advice
  or helper calls can lose the enclosing thread state does not by itself justify a test for
  hypothetical nesting.
- Shared mechanisms have central test coverage. An instrumentation test repeats an edge case
  covered centrally only when it also exercises behavior specific to that instrumentation.
- Focused unit tests cover nontrivial helper logic that is hard to isolate through normal library
  operations and not already covered by integration tests. Each case exercises distinct behavior
  rather than enumerating branches or combinations of mocked responses.
- Direct javaagent helper tests use same-package access and follow the
  [Gradle suite placement rules](instrumentation-gradle.instructions.md#dependencies-classpaths-and-naming).
- In ordinary instrumentation integration tests, assert emitted telemetry rather than inspecting
  helpers through reflection or `AgentClassLoaderAccess`, even when the test needs transformed
  classes or agent-populated state. Reserve those mechanisms for tests of class loading, helper
  injection/isolation, or reflective behavior itself.
- Test supported behavior. Do not add tests that only prove
  removed settings are ignored, or preview variants that repeat the same behavior.
  For configuration wiring, test the real initialization path and emitted telemetry,
  not just helpers.
- Do not add historical-absence assertions merely because telemetry
  or functionality was removed or made opt-in. An absence assertion must verify
  a supported contract that would merit testing even if the previous behavior
  had never existed; do not mechanically replace old presence assertions with
  absence assertions in unrelated integration or smoke tests. Keep focused
  coverage for supported feature settings and opt-in/opt-out behavior, as well as exact assertions
  of supported telemetry.
- Instrumentation selectors such as `otel.instrumentation.<name>.enabled`
  are escape hatches for buggy instrumentation, not general telemetry-tuning
  settings. Do not use per-instrumentation tests to verify generic selector behavior or
  alias wiring. This includes module name-list assertions, enable/disable matrices, precedence,
  legacy-name handling, flat/YAML parity, warning checks, and dedicated JVM variants or test
  projects. Test shared enablement and alias-helper behavior centrally. Keep coverage for feature
  settings and instrumentation behavior; tests may use selectors to isolate that behavior.

## General patterns

- In Java, keep JUnit test classes and test methods package-private unless broader visibility is
  required.
- Use AssertJ (`assertThat(...)`) for assertions in test code. Do not
  use JUnit `Assert.*` or Hamcrest `assertThat`.
- In Java tests that statically import
  `io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat`, do not also import
  `org.assertj.core.api.Assertions.assertThat`. `OpenTelemetryAssertions` extends `Assertions`,
  so its import covers ordinary assertions as well as telemetry assertions.
- Do not add AssertJ `.as(...)` descriptions or `.withFailMessage(...)` in
  tests. Direct assertions whose failure output already shows the unexpected
  values are preferred. Preserve the existing `.as(...)` descriptions in AgentTestRunner.
- Test methods do not need `throws Exception` clauses unless actually required.
  Do not introduce wrappers, exception-catching lambdas, `assertThatCode`, asynchronous
  execution, or polling solely to narrow a test method's `throws` clause.
  A clean non-checked wait such as `join()` is fine when behavior remains appropriate;
  keep checked waits when needed, including `Future.get(timeout, unit)` and
  `assertThat(latch.await(timeout, unit)).isTrue()`.
- Prefer a common exception type when the handler applies to that whole category, such as
  `ReflectiveOperationException` when any reflection failure should fail test setup.
  Keep multi-catch when only the listed types should trigger the handler, such as falling back
  to an older API only when a class or method is missing. Do not widen a catch just to check the
  original types with `instanceof`.
- Prefer binding test servers to port `0` when they expose the actual bound port.
  Wait for binding to complete before reading the port and connecting clients;
  keep the server bound rather than probing and releasing a port.
  When ports must be chosen before the server starts, use `PortUtils` to coordinate
  allocations across test processes. Use `findOpenPorts(count)` for a consecutive
  range instead of assuming adjacent ports are available.
- In Scala tests, import `org.assertj.core.api.Assertions.assertThat` for generic assertions,
  including collection assertions on telemetry such as `Iterable[SpanData]`. Call
  `OpenTelemetryAssertions.assertThat(...)` explicitly for overloads declared by
  `OpenTelemetryAssertions`, such as the one for a single `SpanData`. Scala does not resolve
  inherited AssertJ overloads through `OpenTelemetryAssertions`. Do not statically import both
  `assertThat` methods.
- Assert complete exported traces with `waitAndAssertTraces(...)` and metrics
  with `waitAndAssertMetrics(...)`. Do not use fixed sleeps to wait for telemetry or
  check its absence.
  Use direct assertions only at a known checkpoint, such as after a synchronous call with
  inline span export or after subscribing to a test-controlled publisher but before sending
  a terminal signal. If background work could emit telemetry by that point, wait for it to
  reach the checkpoint. Flush buffered telemetry before reading. After synchronous metric recording,
  use a single snapshot rather than polling when the test SDK force-flushes on read.
  The trace DSL retries the complete assertion and preserves trace grouping; do not flatten
  `testing.spans()` after a wait to repeat the same exact assertion. Synchronized ad hoc or
  cross-trace filtering remains appropriate when the DSL cannot express the assertion.
- To check that no spans were exported, assert that the exported span list is empty at a
  known checkpoint: use `testing.spans()` with `InstrumentationExtension` or
  `testing.getExportedSpans()` with `InstrumentationTestRunner`. `waitForTraces(0)` does
  not wait and can miss exported spans from incomplete traces.
- To verify which span, if any, is current inside a callback or task, start a span there, for
  example with `testing.runWithSpan(...)`, and assert its parent or root with `hasParent(...)` or
  `hasNoParent()`. Do not capture `Span.current()` for comparison, compare span or trace IDs, or
  check `isValid()`; a valid current span in the expected trace can still be the wrong parent.
  Let the span inherit the context already current there. Do not make a captured context current
  first or set the parent explicitly; either can hide a propagation failure. An existing span
  assertion makes a direct current-span check redundant only if it verifies the same inherited
  parentage for every invocation the check covers. Distinguish probes for otherwise identical
  invocations with different expected parents using an identifier independent of the inherited
  context. Keep direct assertions for what trace structure cannot show, such as custom `ContextKey`
  values, baggage, recording state, or API bridge identity.
  Focused unit tests of scope or wrapper helpers may assert the current context directly when
  emitting spans would add telemetry setup the test otherwise doesn't need.
- Within a trace, use `hasSpansSatisfyingExactly(...)`. The trace DSL orders spans parent-first
  and sorts siblings by start time, so this also asserts sibling start order. Prefer
  `hasParent(trace.getSpan(i))` when that order fixes the parent's index.
  Use `hasSpansSatisfyingExactlyInAnyOrder(...)` only when correct executions can start sibling
  spans in different orders, such as in concurrent tasks or callbacks on other threads. With
  unordered matching, select spans by identity or relationship if reordering sibling subtrees can
  change their index. `testing.spans()` returns exporter order, not execution order.

## Parameterized cases

- Prefer `@ParameterizedTest` for repeated input/output scenarios using the same setup and assertion
  flow.

- Use `Arguments.argumentSet("scenario", ...)` in a nearby private static `Stream<Arguments>`
  method source when the label explains something the arguments don't already show, such as why a
  mismatch is expected. Don't pass the label as an unused test parameter with
  `@ParameterizedTest(name = "{0}")`. Keep `@CsvSource` for small, readable tables of literals that
  don't need scenario labels.

- Keep each row coherent. Split cases requiring materially different control flow, including how
  they drive or verify completion (such as requiring a specific command to fail instead of
  expecting all commands to succeed). Prefer plain arguments over a dedicated `TestCase` wrapper;
  use a structured expected value only when it materially clarifies the assertions.

## Resource lifecycle

- Keep mutable fixture state scoped to the test invocation or class that owns it. Use local
  variables or `PER_METHOD` instance fields for per-test state. With `PER_CLASS`, use per-test
  instance fields only when tests using them run sequentially and reset the fields for each
  invocation. For class-scoped state, use instance fields with
  `@TestInstance(Lifecycle.PER_CLASS)`, or initialize the fixture in `@BeforeAll` and clean it up
  after the class that initialized it. If a static field is reused for fixtures owned by different
  classes, reinitialize it for each owner and keep those fixture lifetimes from overlapping.

- When auditing shared fixture fields, identify which tests can access the same state and how that
  can cause stale state or missed cleanup. Check Gradle project and test task boundaries before
  reporting cross-class interference in the same JVM.

- Use try-with-resources for owned resources whose lifetime ends before later test steps,
  especially when assertions or other work can throw, such as a `Scope`, Mockito
  `MockedStatic`, response body, or short-lived stream. Avoid introducing an empty block
  solely to replace a simple acquire-then-immediately-close sequence. Preserve the intended
  cleanup boundary.

- When several resources share a try-with-resources header, declare them so that closing in
  reverse declaration order matches the intended nesting.

- If a wrapper constructor can fail and leave an owned stream open, arrange cleanup before
  calling it. For example, declare the file stream first in try-with-resources for
  `ObjectOutputStream` or `JarOutputStream` with a `Manifest`: both write during construction.
  Register both only if closing the wrapper leaves the stream open or a second close is safe.
  Do not separately register borrowed streams; streams with a no-op `close()`, such as
  `ByteArrayOutputStream`, need no separate cleanup.

- Prefer plain `@AfterEach` or `@AfterAll` when direct cleanup is safe. Use `AutoCleanupExtension`
  in JUnit-managed tests when deferring cleanup simplifies teardown or protects partially completed
  setup. Reuse an existing extension registered for the right lifecycle.

- Register deferred cleanup as soon as the test acquires a resource it owns, before a later
  operation or assertion can fail. For example, register an environment's shutdown before
  creating a client that uses it. If `start()` itself acquires the resource and releases it on
  failure, registering after `start()` returns is enough. If failed startup can leave resources
  behind, register before `start()` only if cleanup is safe after an unsuccessful start;
  otherwise, use the library's supported failure cleanup.

- Give each resource one cleanup owner on each success or failure path. If a framework takes
  ownership during setup, account for its rollback: it may already have cleaned up the resource
  even if setup never returned successfully.

- Register owners before dependent resources so the extension's reverse cleanup order closes
  dependents first.

- Use `deferCleanup` for per-test resources and `deferAfterAll` for class-scoped resources. To use
  `deferAfterAll` with `@RegisterExtension`, register the extension in a static field or a
  `PER_CLASS` instance field so JUnit runs its class callbacks. Class-scoped callbacks run after
  the outermost class, not after each `@Nested` class. The extension resets its class scope after
  cleanup, so an inherited static registration can serve successive outermost classes. Do not share
  an extension instance between concurrently running outermost classes or use it for per-test
  cleanup across concurrent tests.

- Name the `@RegisterExtension` field or val for `InstrumentationExtension` `testing` by default
  in Java, Kotlin, and Scala. If another fixture in scope, including an inherited fixture, already
  uses `testing`, name the registration `extension` rather than shadowing or qualifying the fixture
  reference. Use role-specific names when multiple instrumentation extensions need distinct names.

- In Java, register `InstrumentationExtension` in a `static final @RegisterExtension` field. In
  Kotlin, use an `@RegisterExtension` companion-object `val` with a backing field. The JUnit Jupiter
  version used here accepts private static fields, so `@JvmField` is not needed; `@JvmStatic` affects
  accessors, not field registration. If fixture ownership requires an instance `@RegisterExtension`
  field, use a `PER_CLASS` test class. Both forms run class-level callbacks, including the
  suppressed advice-error check in javaagent tests.

- In Scala, register an extension that needs class-level callbacks, such as `InstrumentationExtension`
  or an `AutoCleanupExtension` used with `deferAfterAll`, as a named instance `@RegisterExtension val`
  on a `PER_CLASS` test class. JUnit does not scan the companion object's fields for registration.

## Metrics

- `DbConnectionPoolMetricsAssertions.assertConnectionPoolEmitsMetrics()` already waits for each
  expected pool metric. Keep the asserted pool state valid until it returns, including borrowed
  connections needed to observe a used-connection point.
- When using metric absence to check what an operation records, clear earlier captured metrics
  before the operation if they could match the assertion. `testing.clearData()` force-flushes
  before discarding captured data, so clearing after updating a removed source can hide an
  unexpected delta. If a removed synchronous instrument still exports a cumulative value,
  assert that the value is unchanged instead.
- Prefer one fresh collection after synchronous removal. `testing.metrics()` force-flushes but
  includes earlier exports, so discard stale exports before collecting for a callback removal
  check. `InMemoryMetricReader.collectAllMetrics()` collects directly. Use a scope-wide assertion
  only when all metrics in that scope should stop; otherwise check only the removed source.
- For asynchronous removal, wait for a completion signal or poll a condition that proves removal.
  Absence is such a condition only if every fresh collection would report the source while it is
  active. Do not retry a post-removal absence assertion if retries can discard unexpected samples,
  such as by consuming deltas or clearing capture between reads. Do not sleep for the exporter
  interval.

## Discarding setup and cleanup telemetry

- Inspect setup and cleanup operations before each `testing.clearData()` and
  before an `InstrumentationExtension` lifecycle clear, not just the final
  telemetry assertions. When an operation can complete or export spans
  asynchronously, wait for its traces before clearing. A synchronous client
  call returning does not by itself establish that all telemetry was captured.

- For telemetry that is only being discarded, use
  `testing.waitForTraces(expectedTraceCount)`. Do not introduce span-name or
  attribute assertions, `waitAndAssertTraces(...)`, or assertion helpers solely
  to wait for setup telemetry. Keep assertions when that telemetry's contents
  are themselves part of the behavior under test.

  For a required mid-test reset after a command producing exactly one completed trace:

  ```java
  jedis.lpush("wrong-type", "value");
  testing.waitForTraces(1);
  testing.clearData();
  ```

- Use the total trace count expected at that point and wait for all setup
  traces, not just the first one. Add a count-based wait only when the count
  is deterministic. If retries, concurrent/background work, or external-system
  behavior can vary it, use an appropriate completion signal rather than
  guessing a count or adding a sleep.

- `InstrumentationExtension` already clears captured telemetry before each
  test. Keep any necessary wait at the end of setup or cleanup even when
  removing a redundant explicit clear. Do not add or keep an explicit clear
  solely for per-test isolation; keep explicit clears for required mid-test resets.

- Do not wait for spans that intentionally remain open until the operation
  under test completes, such as an unfinished pipeline or transaction.

## AssertJ idioms

- Prefer AssertJ size, emptiness, and membership assertions on the value itself. Their failure
  messages show the value being checked, not just a number or boolean:

  | Instead of                                            | Prefer                           |
  | ----------------------------------------------------- | -------------------------------- |
  | `assertThat(list.size()).isEqualTo(N)`                | `assertThat(list).hasSize(N)`    |
  | `assertThat(list.isEmpty()).isTrue()` / `.hasSize(0)` | `assertThat(list).isEmpty()`     |
  | `assertThat(list.contains(x)).isTrue()`               | `assertThat(list).contains(x)`   |
  | `assertThat(map.containsKey(k)).isTrue()`             | `assertThat(map).containsKey(k)` |

  Use `hasSize(N)` for string length, map size, and array length too. For types plain AssertJ
  doesn't support, use a type-specific `assertThat` such as
  `OpenTelemetryAssertions.assertThat(Attributes)`, or an equivalent view such as `asMap()`. Keep
  the boolean or numeric check when neither exists, or when the type's own `isEmpty()` or `size()`
  is the behavior under test.

- Prefer `containsExactly(...)` to indexed equality checks when the test checks the full
  sequence in order. The expected sequence can be written out or generated from the test's
  inputs. Keep per-element checks if the rewrite needs an extra loop just to collect actual
  values.

- Omit a separate size, length, or emptiness assertion when a content assertion already verifies
  it. `containsExactly(...)` and `containsExactlyInAnyOrder(...)` verify the count even after a
  one-to-one `extracting(...)`. For collections, `contains(...)` and `containsOnly(...)` with
  at least one expected element verify non-emptiness but not exact size. Both `allSatisfy(...)`
  and `allMatch(...)` pass on an empty collection. Standard equality with an expected string,
  list, or map also verifies length or size. Keep a size or emptiness check that guards indexing
  or I/O, even if a later content assertion also verifies it.

## Span attributes

- Prefer `hasAttributesSatisfyingExactly(...)` over `hasAttributesSatisfying(...)`
  — the non-exact variant **silently ignores unexpected attributes**. Also
  prefer it over `hasAttributes(...)` for consistency.
- For zero-attribute span assertions, use `hasTotalAttributeCount(0)`.
- `hasTotalAttributeCount(...)` paired with `hasAttributesSatisfyingExactly(...)`
  is redundant — the exact variant already validates the count. Remove the
  count call.
- Metric points are different: there is no `hasTotalAttributeCount(...)` on
  metric points, so use `point.hasAttributes(Attributes.empty())` for empty
  metric-point checks.
- In test assertions and shared assertion helpers, including expected
  `Attributes` and asserted lookups, use a stable or incubating semconv
  `AttributeKey` constant when its name and type match exactly. If both stable
  and incubating constants match, use the stable one (for example,
  `RpcAttributes.RPC_STATUS_CODE` instead of its deprecated incubating alias).
  Do not change an asserted key to fit a constant.
- Create assertion-only keys inline when no exact semconv constant exists.
  This includes semconv templates such as `http.request.header.<key>`, for
  example `stringArrayKey("http.request.header.x-test-request")`.
- Do not introduce redundant `(long)` casts in `equalTo(longKey(...), value)`
  when `value` is already an `int` — the `equalTo(AttributeKey<Long>, int)`
  overload exists. Keep the cast when a nullable conditional expression such
  as `condition ? (long) intValue : null` must produce a boxed `Long`; removing
  it can select the primitive overload and unbox `null`.

## Attribute-assertion lambda parameters

- Inside a `satisfies(AttributeKey, lambda)` attribute-assertion the lambda
  parameter is an `AbstractAssert` (e.g. `AbstractStringAssert<?>`), not the raw
  value. Fluent calls like `taskId.contains(jobName)` are already proper
  assertions — do **not** wrap them in `assertThat(value.contains(x)).isTrue()`,
  which degrades the failure message.

- Name the outer parameter `val` in Java (or `value` in Kotlin and Scala, where
  `val` is reserved). Use `v` only for a nested inner-lambda parameter.

  This guidance applies only to attribute-assertion `satisfies(...)`; for
  `span.satisfies(...)`, `point.satisfies(...)`, etc. use a descriptive name
  (`spanData`, `pointData`, `result`).

  It also applies only to lambdas written **directly inline** as the
  `satisfies(AttributeKey, lambda)` argument, where the attribute key already
  documents what is being asserted. Lambdas passed to a custom helper such as
  `assertExceptionLog(typeAssertion, messageAssertion)` keep descriptive parameter names,
  even when the parameter is the same `AbstractStringAssert` type. In those helpers, descriptive
  parameter names identify the attribute each lambda asserts; renaming multiple parameters to `val`
  loses that context.
