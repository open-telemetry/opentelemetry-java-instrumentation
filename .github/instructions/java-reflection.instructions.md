---
applyTo: "**/*.java,**/*.kt,**/*.scala,**/*.groovy"
---

# Java reflection and method handles

Apply these rules to reflection-based compatibility code.

## Prefer direct access

- Prefer a direct Java call when supported library versions expose a compatible member and ordinary
  Java access works. This gives the compiler and Muzzle a clear view of the dependency. Use reflection
  only when compatibility, access, or runtime discovery requires it.

## Cache repeated runtime lookups

- Cache reflective method lookups that recur during normal operation, such as for each request or
  response. Cache expected misses too, so absent members are not probed repeatedly. Lookups
  confined to tests or to setup outside those paths, such as service-name detection or instrumenter
  construction, do not need a cache.

- Scope each cached result to the types it applies to. An accessor for a shared interface or base
  class can serve instances of that same type across class loaders. When the lookup result depends
  on the runtime class, as with getters on unrelated Twilio resources, distinguish classes by
  identity rather than by name.

- Reflection caches must not prevent class unloading. A `Method` in `Cache.weak()` can still keep
  its declaring class and loader alive: only the key is weak. A `static final` accessor is fine in
  a helper whose class loader does not outlive the referenced types.

  With `ClassValue`, the key class holds a strong reference to the cached value. If the key class
  can outlive the instrumentation helper's loader, the value must not retain that loader, even
  indirectly. An instrumentation-defined holder retains its defining loader even if all its fields
  hold JDK objects. On OpenJDK 9 through 11, a cached `Method`, `Constructor`, or `Field` can also
  retain the caller class after an access check. Prefer a method handle that does not retain the
  helper's loader through its target, signature, bound arguments, or adapters.

## Choose the mechanism for the job

- Choose reflection or a method handle based on access and calling requirements. Do not choose
  `MethodHandle` solely for an assumed performance advantage.

  | Situation | Preferred approach |
  | --- | --- |
  | A method handle is needed and the supported signatures are known | Cached `MethodHandle` using `findStatic` or `findVirtual`; try the known version-specific alternatives |
  | Access requires a target-associated lookup, or `CallSite` linking is part of the design | `MethodHandle` |
  | Setup performs a one-time call, construction, or field access | `Method`, `Constructor`, or `Field` |
  | The supported method signatures aren't known ahead of time | Reflective discovery using `Method`, `Constructor`, or `Field` |
  | Code receives reflection objects or inspects member metadata | `Method`, `Constructor`, or `Field` |
  | The caller deliberately handles `InvocationTargetException` | `Method` or `Constructor` |

- Mixed use of reflection objects and method handles does not itself require
  conversion.

### Choose the lookup scope

- Limit optional lookups to the feature that needs the result, including its setup. For example,
  a WebFlux client that does not use Reactor Netty must not trigger a Reactor Netty probe.

- Use a class literal instead of a name lookup for a type already required at the lookup site.
  When loading a type by name, use a loader that resolves the type the instrumented code uses,
  such as the receiver's loader or, for signature types, the declaring class's loader, for example
  `Class.forName(name, false, declaringClass.getClassLoader())`. The helper's loader may not see
  that type or may resolve a different class with the same name.

- Use reflective discovery only when the supported method signatures aren't known ahead of time or the
  code needs reflective metadata. On HotSpot, `getMethod` obtains declared public methods on each class it
  searches; `getDeclaredMethod` obtains all declared methods of the class. Constructing those `Method`
  objects resolves their parameter, return, and declared exception types. A missing dependency in an
  unrelated method can therefore break the lookup with `NoClassDefFoundError`. Exact method-handle
  lookup avoids this broad enumeration.

- If a `Method` is already available and a method handle is needed, use `lookup.unreflect(method)`
  instead of reconstructing its signature to look up the same method again. Derive follow-on
  accessors from `method.getReturnType()` rather than loading that type again by name.

## Separate access from invocation

- First determine how the code may access the member. Then choose how to invoke it. Use a
  target-associated or class-loader-specific lookup when package, module, or class-loader boundaries
  require one. Escalate access, such as with `privateLookupIn`, only when ordinary access checks
  would deny it. Do not narrow a caller lookup solely to reduce privileges unless the lookup object
  itself is shared with other code.

- Use `setAccessible(true)` only when the code needs access that ordinary Java access checks would
  deny.

- When code already holds a `Method`, `Constructor`, or `Field`, prefer invoking it directly.
  Convert it to a `MethodHandle` when an API you call requires one, when it avoids retaining a
  class loader, or when it simplifies invocation, such as letting methods and fields share one
  cached invocation path.

## Preserve failure behavior

- `Method.invoke` wraps a target exception in `InvocationTargetException`.
  `MethodHandle.invoke` and `invokeExact` propagate the target throwable directly. Choose the form
  that matches the caller's catching, unwrapping, logging, and fallback behavior.

- Lookup and invocation failures in javaagent advice and its helpers, including work they defer to
  registered instrumentation callbacks, must not escape into application code. Executable advice
  with fallible bodies suppresses unexpected failures; helpers log them where they occur unless they
  are expected optional probes.
