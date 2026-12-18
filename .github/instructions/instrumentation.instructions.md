---
applyTo: "instrumentation/**/*,instrumentation-api/**/*,instrumentation-api-incubator/**/*,settings.gradle.kts"
---

# Instrumentation contracts

Apply these rules to instrumentation modules and packages.

## Telemetry extraction

- Telemetry extraction should not initiate network I/O, wait for operation completion, or drive client
  execution. Use library getters when they expose available data. If an accessor performs those
  operations, use an existing callback or capture the value when the library records it; otherwise omit
  the unavailable attribute.
- For telemetry-only reads, when a library can deliver missing or malformed data to the application,
  prefer a non-throwing accessor and omit the unavailable telemetry value without changing library
  validation or the application result. For example, use OpenAI's `_field().asKnown()` when its
  typed getter can throw.
- Treat library sentinels for unreported values as absent before recording or merging telemetry.
  If a later chunk carries no update for a field, keep its last reported value. Preserve genuine
  zero or empty values when the convention permits them.
- Guard fallible telemetry work in callbacks that run outside advice, such as publisher subscription
  and signal callbacks. Keep forwarding the original result or signal outside the guard so
  application failures are not suppressed. Log unexpected instrumentation failures the guard
  catches at debug level (`FINE` for JUL).

## Module boundaries

- Instrumentation Gradle modules can support multiple library versions, including major versions.
- Separate modules are needed when compatibility or build constraints prevent sharing.

## Directories and subprojects

- For a third-party single-version module, use only the major and minor components of its minimum
  supported version in the name. For example, use `rxjava-2.0` for a minimum of `2.0.6`. Keep the
  exact version in dependency and Muzzle declarations where applicable.
  Versionless modules are for JDK/standard-library instrumentation, such as `jdbc` or `executors`.
- Multiple versions grouped under a parent repeat the component prefix in each child, such as
  `yarpc/yarpc-1.0` and `yarpc/yarpc-2.0`.
- Standard subproject leaves are `javaagent`, `library`, and `testing`; `bootstrap` contains
  helpers that must be visible from the bootstrap loader. Register subprojects explicitly in
  `settings.gradle.kts`.
- Use `testing` for shared test code. Name a project supplying a specific fixture with a `test-`
  prefix and what it provides, even if it has its own tests: for example, runtime telemetry uses
  `test-webapp`. Use `test-apps` for a directory grouping test applications.
- Shared modules use `<library>-common` for version-independent utilities,
  `<library>-common-<major.minor>` when they require that minimum library version, and
  `<library>-common-<variant>` for an API variant such as `servlet-common-javax`.
  Preserve the full component/group prefix, such as `spring-cloud-gateway-common`.

## Package naming

- Use `io.opentelemetry.instrumentation.<library>...` in library package declarations and
  `io.opentelemetry.javaagent.instrumentation.<library>...` in javaagent declarations. The
  [package-name checker](../scripts/check-package-names.sh) checks production Java directories, not
  package declarations. Honor the layout exceptions listed there.
- Encode each version as one package segment, such as `v4_0`.
- Keep `spring` as its own segment in new OpenTelemetry javaagent packages under
  `instrumentation/spring/`, as in `io.opentelemetry.javaagent.instrumentation.spring.webmvc.v6_0`.
- In library and javaagent common modules, keep `common` in the package prefix and follow the
  module's token order. For example, `couchbase-common-2.0` uses `couchbase.common.v2_0`, and
  `jsf-common-jakarta` uses `jsf.common.jakarta`.
