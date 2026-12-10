---
applyTo: "instrumentation/**/javaagent/**/*.java,instrumentation/**/javaagent*/**/*.kt,instrumentation/**/bootstrap/**/*.java,instrumentation/**/bootstrap/**/*.kt,instrumentation/**/javaagent-integration-tests/**/*.java,instrumentation/**/javaagent-integration-tests/**/*.kt,javaagent/**/*.java,javaagent/**/*.kt,javaagent-bootstrap/**/*.java,javaagent-bootstrap/**/*.kt,javaagent-tooling/**/*.java,javaagent-tooling/**/*.kt,examples/**/instrumentation/**/*.java,examples/**/instrumentation/**/*.kt,smoke-tests/extensions/test-extension/**/*.java,smoke-tests/extensions/test-extension/**/*.kt,testing/agent-exporter/**/*.java,testing/agent-exporter/**/*.kt,testing-common/integration-tests/**/*.java,testing-common/integration-tests/**/*.kt"
---

# Javaagent advice and scope ownership

Apply these rules to executable Byte Buddy advice and the helpers it calls.

## Advice structure and transformation

- Keep advice in static nested classes with no instance fields and static entry points.
  Advice classes and entry points remain public for invokedynamic method-handle dispatch.
  Give each advice class class-level `@SuppressWarnings("unused")`, not per-method suppressions.
- Entry and exit method names must agree with their annotation. Do not name
  `@Advice.OnMethodExit` advice `onEnter`, or `@Advice.OnMethodEnter` advice `onExit`.
- Explicitly set `inline = false` on both `@Advice.OnMethodEnter` and `@Advice.OnMethodExit` in
  production. The only production exceptions are
  `instrumentation/internal/internal-class-loader` and
  `instrumentation/internal/internal-lambda`. Test fixtures may intentionally exercise inlined
  or mixed advice. Mixing inlined and non-inlined advice disables automatic helper isolation.
- Use ordinary OpenTelemetry APIs in non-inlined advice and helpers. Static interface calls in
  inlined advice targeting pre-Java-8 class files go through a Java-8-compiled helper.
  Helpers are ordinary compiled methods even when nested in an advice class.
- Omit explicit `typing = Assigner.Typing.DYNAMIC` on `@Advice.AssignReturned` mappings,
  including nested argument and field mappings, when `ForceDynamicallyTypedAssignReturnedFactory`
  supplies it. The agent installs it by default in `TypeTransformer.applyAdviceToMethod(...)`.
  Adding parameter bindings with `bind(...)` preserves the factory.
  Check the effective factory when building advice directly or replacing the supplied mapping.
  Forced typing does not configure advice parameter bindings such as `@Advice.Argument` or
  `@Advice.Return`. Dynamic typing never makes an incompatible replacement safe.

## Failures and exceptional exits

- Executable enter and exit advice with fallible bodies needs `suppress = Throwable.class`,
  including when the possible failure is in a helper. Instrumentation and its helpers must not
  let unexpected failures break application code. Let the installed default advice handler log
  failures that reach it without skipping cleanup, fallback, or independent telemetry. Do not
  catch again in a helper just to log the same failure. Log unexpected failures handled locally;
  expected optional probes may be silent.

  Inspect how advice is registered before applying an exception. Suppression is unnecessary for:

  - test code;
  - intentional internal infrastructure, such as class-loading/lambda support where swallowing
    an error would corrupt operation;
  - provably throw-free bodies, such as returning a literal or reading a field with no possible
    null dereference;
  - dummy advice registered with `none()` solely to trigger helper injection, because it never runs.

  Do not classify library calls, iteration, or reflection as throw-free. A helper call in a dummy
  advice body does not make suppression useful.

- Exit advice owning a scope, span, call-depth increment, or temporary state runs on exceptional exits
  with `onThrowable = Throwable.class` and releases what entry acquired. In the same advice, guard
  success-only work with `@Advice.Thrown` unless control flow already skips it on failure.
  Return-only advice with no cleanup omits `onThrowable`: on an exceptional exit, `@Advice.Return`
  receives null or zero rather than a real result. Suppression and exceptional-exit selection solve
  different problems.

## Raw scope ownership

- In ordinary code, acquire a scope at the call site with try-with-resources only when work needs
  the context to be current:

  ```java
  try (Scope ignored = context.makeCurrent()) {
    doWork();
  }
  ```

- When paired advice carries a raw `Scope` through `@Advice.Enter`, acquire it directly in enter
  advice and close that same scope in exit advice. A general helper returns the context or other
  state, not an open raw scope that obscures who closes it.

  ```java
  @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
  public static @Nullable Scope onEnter(@Advice.Argument(0) Request request) {
    Context context = startContext(request);
    if (context == null) {
      return null;
    }
    return context.makeCurrent();
  }

  @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
  public static void onExit(@Advice.Enter @Nullable Scope scope) {
    if (scope != null) {
      scope.close();
    }
  }
  ```

- Complete setup that can fail under supported usage before starting the span and before
  `makeCurrent()` unless it needs the started span or the operation context to be current,
  respectively. Pass the operation context explicitly when possible. On setup failure, close any
  scope you acquired and end any operation you started unless another owner is guaranteed to end
  it on that path. If registration can fail after installing a handler, ensure the fallback and
  surviving handlers end the operation only once.

- Close owned scopes at the first safe point, in reverse acquisition order. If completion needs
  none of their contexts to be current, close them all before any other completion work.
  This prevents suppressed failures from leaking context and avoids keeping it current unnecessarily.
  Use `finally` for scope closure only when earlier completion work intentionally needs a scope's
  context to be current.

- Repository instrumentation assumes `Context.makeCurrent()` and `Scope.close()` do not throw.
  Do not add defensive catches or `finally` blocks solely for hypothetical failures from those calls;
  this is a coding assumption, not a guarantee about arbitrary `ContextStorage` implementations.

## AdviceScope state

- A dedicated `AdviceScope` may own acquisition and closure through `start()` and `end()`.
  Use those names for ordinary scope factories and completion methods rather than one-off
  `create()` names.

### Nullable state for conditional instrumentation

- Use `@Nullable AdviceScope` by default when entry can skip acquiring a scope and those paths have
  no exit work. `start()` returns null when no scope is acquired. A present `AdviceScope` has
  non-null `Context` and `Scope` fields; `end()` closes the scope unconditionally.

  ```java
  public static class AdviceScope {
    private final Request request;
    private final Context context;
    private final Scope scope;

    @Nullable
    public static AdviceScope start(Request request) {
      Context parent = Context.current();
      if (!instrumenter().shouldStart(parent, request)) {
        return null;
      }
      return new AdviceScope(request, instrumenter().start(parent, request));
    }

    private AdviceScope(Request request, Context context) {
      this.request = request;
      this.context = context;
      this.scope = context.makeCurrent();
    }

    public void end(@Nullable Throwable throwable) {
      scope.close();
      instrumenter().end(context, request, null, throwable);
    }
  }
  ```

  Paired exit advice runs on exceptional exits and calls `end()` only when the returned state is
  non-null.

### Exit bookkeeping without a scope

- Retain state when exit still has work without a scope, such as balancing call depth or capturing
  a pipelined Jedis command's peer after send. That state may carry nullable tracing fields; guard
  only the optional tracing work. Return null on paths with neither a scope nor other exit work.

- Close thread-bound scopes on the thread where they opened and end asynchronous spans at their
  actual completion.
