---
applyTo: "instrumentation/**/metadata.yaml,instrumentation-docs/src/main/resources/shared-config-definitions.yaml"
---

# Instrumentation metadata

## Entry shape

- Use these fields to describe configuration settings:

  | Field | Meaning |
  | --- | --- |
  | `name` | Flat property name; omit only for declarative-only settings |
  | `declarative_name` | Supported YAML path |
  | `type` | Flat-form `boolean`, `string`, `list`, `int`, or `map` |
  | `description` | User-facing behavior |
  | `default` | Fixed value when unset |
  | `deprecated` | Marks a deprecated setting |
  | `replaced_by` | Replacement setting name |
  | `examples` | Optional module-specific non-obvious formats |
  | `declarative_type` | Different YAML shape: `structured_list` or scalar `string`, `boolean`, `int` |
  | `declarative_schema` | Per-item object schema for a structured list |

- In `replaced_by`, use the replacement's flat property name if both settings have a flat form.
  Otherwise, use its YAML path if both have a declarative form. If they share neither form, use
  the replacement's available name. For example, the YAML-only `general.semconv_stability.opt_in`
  points to `general.stability_opt_in_list` even though the replacement also has a flat name.
  Deprecated entries are excluded from generated configuration examples.

- When unset behavior depends on another setting or runtime state, omit `default` and explain the
  fallback in the description. A fixed value in the generated YAML example can override the fallback.

## Shared settings

- `instrumentation-docs/src/main/resources/shared-config-definitions.yaml` separates:

  - `configurations`, reused by specific modules through `- ref: <id>`, including settings read by
    shared helpers such as `DbConfig` or `CommonConfig`;
  - `global_configurations`, read on behalf of all instrumentation, such as semconv selection and
    span suppression, which the generator includes without module refs.

- A setting read for specific modules is not global merely because its reader is in the
  instrumentation API. Put a module-specific override immediately before the common `ref` it falls
  back to. The override has no `default`.

## Structured and scalar declarative forms

- For a YAML list of objects, use `declarative_type: structured_list`. In `declarative_schema`,
  describe the properties the reader accepts. List only unconditionally required keys in `required`
  and state conditional key requirements in the setting description. The generated example uses
  each property's `example`, then `default`, then a name placeholder for required keys; optional
  keys with neither value are omitted. Choose values that work together in one entry and supply
  examples where a placeholder would be unclear.

  For example, a declarative-only rule list has no `name`:

  ```yaml
  - declarative_name: java.common.http.client.url_template_rules
    description: Rules for deriving low-cardinality URL templates from HTTP client request URLs.
    type: list
    default: ""
    declarative_type: structured_list
    declarative_schema:
      type: object
      required: [pattern, template]
      properties:
        pattern:
          type: string
          example: '/users/\d+'
        template:
          type: string
          example: '/users/{id}'
        override:
          type: boolean
          default: false
  ```

- For a scalar override, set `declarative_type` without an object schema. For example,
  `otel.semconv-stability.opt-in` is a comma-separated flat `list` but the declarative
  `general.stability_opt_in_list` is a `string`.

## Flat-to-declarative conversion

- For ordinary `otel.instrumentation.*` names, the bridge removes that prefix, changes hyphens to
  underscores, handles experimental markers, and prefixes the path with `java.`:

  | Flat suffix | Declarative path |
  | --- | --- |
  | `grpc.emit-message-events` | `java.grpc.emit_message_events` |
  | `grpc.experimental-span-attributes` | `java.grpc.experimental_span_attributes/development` |
  | `logback-appender.experimental.capture-code-attributes` | `java.logback_appender.capture_code_attributes/development` |

  A separate `experimental.` segment is removed; an `experimental-` compound prefix remains as
  `experimental_`. Both place `/development` on the corresponding node.

- `SPECIAL_MAPPINGS` handles names outside the mechanical rule, such as general HTTP header capture.
  Consult `ConfigPropertiesBackedDeclarativeConfigProperties` rather than maintaining a second
  mapping inventory. Flat lookup normalizes hyphens to dots, so an already-published YAML spelling may
  work without another special mapping. Preserve it unless validation establishes a mapping gap.

- An intentionally deprecated declarative spelling is documented only on an entry with
  `deprecated: true`; current entries use the current supported spelling.

## Examples

- Add `examples` only for module-specific settings with non-obvious list, pattern, or enum formats,
  not booleans, `general.*`, or `java.common.*`.
