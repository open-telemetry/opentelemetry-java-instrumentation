# Declarative instrumentation configuration

To find the declarative YAML equivalent of a Java agent instrumentation setting, look up its
system property name in [the instrumentation list](instrumentation-list.yaml) and use its exact
`declarative_name`. If you set it through an environment variable, look up the corresponding
system property, as listed in the module's settings. Shared and agent-wide settings are in the
list's `definitions.configurations` section, referenced by id from `configuration_refs` and
`global_configuration_refs`. Not every system property has a declarative equivalent.

Expand the dot-separated `declarative_name` into nested keys under `instrumentation/development`.
Keep any `/development` suffix on the individual key where it appears. Do not simply replace
hyphens with underscores: published declarative keys can have different names or locations. The
declarative YAML schema determines the value shape; a comma-separated flat value does not always
become a YAML sequence.

For example, these JBoss LogManager MDC selectors:

```properties
otel.instrumentation.jboss-logmanager.experimental.mdc-attributes.included=request.*,user-?
otel.instrumentation.jboss-logmanager.experimental.mdc-attributes.excluded=password,*-token
```

have the `declarative_name` paths `java.jboss_logmanager.mdc_attributes/development.included` and
`java.jboss_logmanager.mdc_attributes/development.excluded`. Their native YAML form uses sequences:

```yaml
file_format: "1.1"
instrumentation/development:
  java:
    jboss_logmanager:
      mdc_attributes/development:
        included: [request.*, "user-?"]
        excluded: [password, "*-token"]
```

These are case-sensitive glob patterns, and excluded patterns take precedence over included
patterns. A quoted YAML sequence entry such as `"request,id"` is one literal pattern containing a
comma. In the flat form, the SDK list parser splits at every comma, so that value would instead
produce two patterns, `request` and `id`.

See the generated [declarative configuration examples](declarative-configuration-example.yaml) for
instrumentation settings and their defaults, or build a file with the
[interactive configuration builder](https://explorer.opentelemetry.io/java-agent/configuration/builder).
For SDK settings and how to use declarative configuration, see the upstream [Java SDK configuration documentation](https://opentelemetry.io/docs/languages/java/configuration/#declarative-configuration).
