---
applyTo: "instrumentation/**/*,instrumentation-api/**/*,instrumentation-api-incubator/**/*,settings.gradle.kts"
---

# Instrumentation contracts

Apply these rules to instrumentation modules and packages.

## Telemetry extraction

- Telemetry extraction for an instrumented operation should not add network I/O, waits for
  completion, or client execution that the operation would not otherwise perform. Use library
  getters when they expose available data. If an accessor performs those operations, use an existing
  callback or capture the value when the library records it; otherwise omit the unavailable
  attribute.
- For telemetry-only reads, when a library can deliver missing or malformed data to the application,
  prefer a non-throwing accessor and omit the unavailable telemetry value without changing library
  validation or the application result. For example, use OpenAI's `_field().asKnown()` when its
  typed getter can throw.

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
  helpers that must be visible from the bootstrap loader.
- Use `testing` for shared test code, under the module when only that module's suites use it.
  Name a project supplying a specific fixture with a `test-` prefix and what it provides, even if
  it has its own tests. Use `test-apps` for a directory grouping test applications.
- Shared modules use `<library>-common` for version-independent utilities,
  `<library>-common-<major.minor>` when they require that minimum library version, and
  `<library>-common-<variant>` for an API variant such as `servlet-common-javax`.
  Preserve the full component/group prefix, such as `spring-cloud-gateway-common`.

## Package naming

- Use `io.opentelemetry.instrumentation.<library>...` in library and library-autoconfigure package
  declarations and `io.opentelemetry.javaagent.instrumentation.<library>...` in javaagent
  declarations. The [package-name checker](../scripts/check-package-names.sh) checks production
  Java directories, including top-level `instrumentation-*` projects, not package declarations.
  Honor the layout exceptions listed there.
- Encode each version as one package segment, such as `v4_0`.
- In library and javaagent common modules, keep `common` in the package prefix and follow the
  module's token order. For example, `couchbase-common-2.0` uses `couchbase.common.v2_0`, and
  `jsf-common-jakarta` uses `jsf.common.jakarta`.
