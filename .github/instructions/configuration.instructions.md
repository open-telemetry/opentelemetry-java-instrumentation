---
applyTo: "**"
---

# User-facing configuration

Apply these rules when defining, mapping, reading, or documenting user-facing configuration,
regardless of where its implementation lives. Build-only and maintenance settings are not
user-facing instrumentation configuration.

## Names and stability

- Use `otel.javaagent.*` for the Java agent and `otel.spring-starter.*` for the Spring Boot
  starter when a flat setting configures the distribution itself, the SDK components it installs,
  or which instrumentation modules it enables. For example, `otel.javaagent.capture-thread-attributes=true`
  installs an SDK span processor that can add thread attributes even to spans created by the
  application. The flat keys for whole-module enablement are exceptions to these prefixes
  (for backwards compatibility): `otel.instrumentation.common.default-enabled` for the default
  and `otel.instrumentation.<name>.enabled` for individual modules.
  Keep shared SDK and resource settings and upstream-defined names in their own namespaces,
  even when a distribution reads them.
- Use `otel.instrumentation.*` for flat settings that configure how one or more instrumentation
  modules behave once enabled, even if a distribution reads the settings on their behalf.
- Check both the flat property and declarative YAML form of an `otel.instrumentation.*` setting.
  Flat-property segments use kebab-case and YAML keys use snake_case, subject to the published
  names below.
- Opting into an experimental feature carries no minor-version compatibility guarantee for its
  configuration name, behavior, or experimental telemetry. Experimental features use an
  `experimental` marker in the flat name. In Java-defined YAML, use `/development` when the key
  and its feature-specific parent do not already say `experimental`, as in
  `otel.instrumentation.jdbc.experimental.capture-query-parameters` and
  `java.jdbc.capture_query_parameters/development`; otherwise do not repeat the marker, as in
  `java.grpc.experimental_span_attributes`. Preview flat names use a `preview` marker
  and an unstable YAML form, either `/development` or `preview` in the key. Stable feature names
  need neither marker. An opt-in default does not make a feature experimental.
- Use [VERSIONING.md](../../VERSIONING.md) to determine which settings have a compatibility
  guarantee and when they can be removed. Apply the policy to the published artifact that exposes
  the setting to users, not the internal module that reads it. Settings exposed only through alpha
  artifacts have no compatibility guarantee.
- Outside the intentional 3.0 migration of redundant Java YAML experimental markers, preserve
  already-published names rather than renaming them to match a mechanical conversion or naming
  convention. Use a `SPECIAL_MAPPINGS` bridge entry only when normalized flat-property lookup does
  not resolve the published mapping.
- For a new boolean that controls capture of data defined by a semantic convention, use
  `capture-<data>` in flat properties, `capture_<data>` in YAML, and
  `setCapture<Data>(boolean)` for the corresponding Java builder method. Do not append `.enabled`.
  For a single attribute, derive `<data>` from its key. Omit the first segment if the remainder
  still identifies the data. For a group of attributes, name the group the setting captures.
  Use the same words for `<data>` in all three names. For example, `query.text` from
  `db.query.text` gives `capture-query-text`, `capture_query_text`, and
  `setCaptureQueryText(boolean)`. This rule does not apply to
  [experimental attributes](emitted-telemetry.instructions.md#stability-and-safety).
- Name value transformations separately from capture. For example, `capture-query-text` controls
  whether to include query text, while `query-sanitization.enabled` controls whether to mask values
  in it. Document any interaction, such as capturing JDBC parameters disabling query sanitization.

## Reading settings

- Instrumentation code reads both flat properties and native YAML through the declarative API.
  `ConfigPropertiesBackedDeclarativeConfigProperties` exposes flat values through that API.
  For reads that must happen before a `ConfigProvider` exists, adapt the available source to the
  same API.
- In javaagent instrumentation, read ordinary settings through `DeclarativeConfigUtil`, supplying
  a default for unavailable YAML. Nullable reads are intentional when probing for replacement or
  deprecated names before choosing a default.
- Reserve direct `ConfigProperties` reads in javaagent configuration for bindings in
  `AgentDistributionConfig`: instrumentation enablement and the flat counterparts of
  `distribution.javaagent` settings. Direct reads also remain valid when an SDK SPI or bridge
  contract requires flat access.
- Read module settings under `java.<module>`, shared instrumentation settings under `java.common`,
  and general settings under `general`. HTTP header capture is general configuration.
- Make a declarative `ComponentProvider.getName()` match its YAML node and use snake_case.
- Structured lists, YAML-only settings, and mode-specific initialization paths need declarative-mode
  coverage. Equivalent flat/YAML behavior using shared logic does not need duplicate module tests.
- Prefer default-behavior and module-specific flat-property tests for ordinary settings available
  in both forms. Keep declarative coverage focused on distinct binding, parsing, initialization,
  migration paths, structured settings, and native configuration integration. Single-source
  declarative unit tests are not duplicates.
- Central tests cover shared conversion, defaults, fallback, and precedence. Module tests cover
  caller-specific logic. Before removing redundant variants, verify both kinds of coverage remain.
  Remove fixtures, dependencies, task registrations, and metadata-collection inputs that become
  unused, but retain metadata describing supported settings.

## Deprecated settings and replacements

- For an ordinary setting with a deprecated name, preserve precedence between configuration
  mechanisms (for example, a deprecated Spring property can override its replacement in appender
  XML). Within a mechanism, read the replacement first and read the deprecated name only when the
  replacement is absent. Use the default only when neither name supplies a value.
  Log a `WARN` once at startup when the deprecated value is actually applied. Name the old and
  replacement flat properties, or their declarative paths or native configuration names if there
  is no flat form.
  Carrying both names must not warn when the replacement determines the result. This lets operators
  roll out a shared configuration to old and new deployments without warning on upgraded deployments.
  Deduplicate repeated reads with an existing once-only mechanism, such as a static `AtomicBoolean`
  for one setting or a keyed set for several, unless initialization guarantees one evaluation.

  ```java
  Boolean value = config.getBoolean("new_key");
  if (value != null) {
    return value;
  }
  Boolean deprecatedValue = config.getBoolean("old_key");
  if (deprecatedValue != null) {
    warnOnce();
    return deprecatedValue;
  }
  return defaultValue;
  ```

- Instrumentation enablement aliases are different: enablement resolves an ordered list of equivalent
  names, while warnings are driven by explicit legacy-key presence. A replacement alias may determine
  the result while the legacy alias still warns. Do not use that warning behavior for ordinary
  replacement/fallback settings.

## Structured selectors

- Use noun-based names for structured `included`/`excluded` selectors, such as `mdc_attributes`,
  `headers`, or `request_parameters`. A selector describes the selected resource, not a capture action.
  Java setters likewise use names such as `setMdcAttributes(IncludeExclude)`, not
  `setCaptureMdcAttributes(...)`. Prefer one selector value to paired include/exclude setters; the
  shared `IncludeExclude` type is the intended shape.

  ```yaml
  mdc_attributes:
    included: [trace_id, request_id]
    excluded: [password]
  ```

- Use `IncludeExclude.isEmpty()` to identify a selector with no included or excluded patterns.
  Treat it as absent. If no fallback applies, use the setting's own default: select nothing for a
  none-by-default setting and keep everything for an all-by-default setting. This matches flat
  configuration, which cannot distinguish empty values from unset values. A selector with excluded
  patterns and no included patterns is not empty and selects everything except excluded values.

- Document pattern syntax, case sensitivity, precedence, and absence behavior in the setting's
  property table (or a shared note beside it), metadata description, and public setter Javadoc.
  Describe precedence directly: "Excluded patterns take precedence over included patterns." Do not
  describe it as an order of application that might imply later rules can re-add excluded values.
