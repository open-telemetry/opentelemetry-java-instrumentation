---
applyTo: "**/*.java,**/*.kt,**/*.scala"
---

# Java conventions

Apply these rules to Java code, using the stated exceptions for advice, tests, and public APIs.
The null-comparison rules also apply to Kotlin and Scala.

- **Visibility**: use the narrowest access that works. Static fields should be private,
  except for constant-like fields with uppercase names. For production members exposed solely
  for direct test access, use `// only used by tests` when the declaration has no production
  callers. Use `// visible for testing` when production code also uses the member, but tests
  require broader visibility. Check usages of the exact overload, not just the method or
  constructor name. Keep advice classes and their static entry points public for
  invokedynamic method-handle dispatch. Ordinary helpers may use narrower access when
  their callers and class-loader boundaries permit it. A single public class
  in a module may be needed for Javadoc.
- **Public API**: make public API classes `final` where possible. Declare methods `final`
  only in non-final public API classes. Name public getters `get*` or `is*` for booleans.
  Javaagent singleton accessors
  directly returning stored fields are an exception to getter naming. Public
  implementation classes that are not API belong in an `.internal` package.
- **Field finality**: declare fields `final` where possible.
- **Constant and handle naming**: use `SCREAMING_SNAKE_CASE` for
  immutable value constants, not just because a field is `static final`. These include
  fixed `Duration` values, even when computed from configuration at startup, and canonical
  `INSTANCE`, `EMPTY`, and `NOOP` values. Use uppercase for private `static final` arrays
  of constant or immutable values when they are neither exposed outside the class nor mutated
  after initialization. Semantic keys and handles, including `AttributeKey`, `ContextKey`,
  `MethodHandle`, and `Pattern`, are candidates for uppercase names, not an
  unconditional requirement. A `static final VirtualField` *must* be uppercase
  regardless of visibility or runtime initialization. Loggers, instrumenters,
  helpers, and caches stay lower camel case.
- **Exposed collections**: Use unmodifiable collections or views to prevent accidental mutation of
  shared state. This includes collection constants accessible outside their declaring class and
  retained collections exposed through public APIs. Backed views such as `Map.keySet()` allow
  removal, and `Arrays.asList()` allows `set`.
  Unless an explicit contract requires otherwise, do not add unmodifiable wrappers to private
  collections that never escape, fresh results owned by the caller (including defensive copies),
  or collections passed exclusively to internal collaborators that only read or copy them.
- **Catch parameters**: in catch clauses only, name a used exception `e`,
  or `f` if nested under an `e`; use `t` for a used `Throwable`. `error`
  is acceptable for a specific `*Error` subtype. Unused catch parameters
  are `ignored`, or `ignore` when `ignored` would shadow an outer catch.
- **Suppressions**: place `@SuppressWarnings` on the narrowest affected
  declaration, including a local variable. If the same warning needs suppression
  on multiple local variables in a method, suppress it on the method.
  In test code, if multiple members of the same class need the same warning
  suppressed, suppress it on that class. In production code, keep suppressions
  on the affected members unless the warning concerns the class declaration itself.
  Do not consolidate suppressions across nested class boundaries.
  Byte Buddy advice classes are an exception: `@SuppressWarnings("unused")` belongs
  on the class. Use `"deprecation"` rather than `"OtelDeprecatedApiUsage"` for
  verified intentional deprecated API use.
- **Class organization**: order static fields (final before non-final),
  static initializers, instance fields (final before non-final),
  constructors, methods, then nested types. Place callers before
  callees. A private static initializer helper or `static` block may
  immediately follow its field. Place public static factory entry points
  immediately above constructors; in static utility classes, place the
  private constructor after all methods.
- **Comment placement**: keep behavioral comments beside the code they explain.
- **Null comparisons**: prefer `value == null` and `value != null` to
  `null == value` and `null != value`.
- **Optional**: keep `java.util.Optional` usage to a minimum. Avoid it in public API
  signatures. Avoid it on the hot path unless the instrumented library uses it. See
  [Writing a Java library with better experience (slide 12)](https://speakerdeck.com/trustin/writing-a-java-library-with-better-experience?slide=12)
  for the API design rationale.
- Do not add `final` to parameters or locals.
- Do not flip `value.equals(CONSTANT)` solely for speculative null safety.
- Omit explicit type arguments on generic method calls when type inference
  already works; keep them where compilation actually requires them.
- Document copied or adapted code with `//` provenance comments, not Javadoc.
- Put provenance for an entire top-level class or file after imports, with a blank line before any
  class Javadoc, so substantive Javadoc, annotations, and the declaration stay together.
- Make the copied or adapted scope clear.
- Put provenance above the nested class or method declaration it applies to. For a method
  fragment, name the fragment.
- For constants copied from semantic-convention classes, put one `// copied from ...` credit
  naming the exact source class or nested value class immediately above the first field in each
  uninterrupted run copied from that class. Do not repeat the credit between declarations in that
  run. A blank line or an intervening declaration from another source or with no shared provenance
  ends the run.
- If one copied or adapted implementation spans several members, put its provenance at class
  level and name the affected members or logic.
- Pin source and comparison links to a commit or release tag, not a moving branch. The path and
  any line anchors must point to the cited material at that revision.
- Don't describe a comparison version as the original source unless that origin is known.
- Document non-obvious intentional differences from the source implementation that could be lost
  during an update.
- Preserve third-party copyright and license notices when copying or adapting code. Where Spotless
  applies the `// Includes work from:` license-header boundary, keep that exact marker immediately
  before the third-party notice block. Spotless skips the license-header step for `package-info.java`.
- **Conditional expressions**: avoid directly nested ternaries, even when
  parenthesized. Use named intermediate values, `if`/`else`, or early returns,
  keeping simple ternaries where they improve readability. A ternary inside a
  separate method-call argument does not count as direct nesting. In tests,
  nested ternaries may remain inline in attribute-assertion expected values.

## General nullability guidance

- Annotate nullable production parameters and fields with `javax.annotation.Nullable`, which the
  `otel.java-conventions` Gradle plugin includes as a `compileOnly` dependency.
  `@NonNull` is unnecessary because non-null is the default. The guidance in this section is
  aspirational and may not reflect the current codebase.

- Public APIs should check for null parameters even when they are not annotated as nullable.
  Internal APIs do not need these defensive checks.

- All modules should apply the `otel.nullaway-conventions` Gradle plugin for basic nullable-usage
  validation:

  ```kotlin
  plugins {
    id("otel.nullaway-conventions")
  }
  ```

## Nullable carriers and attribute overloads

- **Nullable carriers**: When overriding `TextMapGetter.get`, `TextMapGetter.getAll`, or
  `TextMapSetter.set`, annotate the carrier with `@Nullable` and guard carrier-specific logic.
  Pure delegation to another getter or setter needs the annotation but not another guard.
  `TextMapGetter.keys` takes a non-null carrier.

  Inline lambdas and method references need neither the annotation nor the guard when the caller
  supplies a non-null carrier. Do not add `@Nullable` in test code.

  ```java
  @Override
  @Nullable
  public String get(@Nullable C carrier, String key) {
    return delegate.get(carrier, key);
  }
  ```

- **Attribute setters**: `AttributesBuilder.put`, `Span.setAttribute`,
  `SpanBuilder.setAttribute`, and `LogRecordBuilder.setAttribute` ignore null values. Pass a
  nullable `String` or a boxed value matching the key directly: for example,
  `span.setAttribute(META_ENABLED, metadata.getEnabled())` uses the nullable generic overload
  when `META_ENABLED` is an `AttributeKey<Boolean>` and the getter returns `Boolean`. Retain
  guards around dereferences or derived computations, such as `view.getClass().getName()`.
  Also guard a nullable `Integer` passed for `AttributeKey<Long>`: Java selects the primitive
  `int` overload and unboxes before the setter runs.

  ```java
  Integer statusCode = response.getStatusCode();
  if (statusCode != null) {
    attributes.put(HTTP_RESPONSE_STATUS_CODE, statusCode);
  }
  ```
