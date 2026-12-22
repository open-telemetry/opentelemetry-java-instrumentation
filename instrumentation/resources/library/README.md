# OpenTelemetry Resource Providers

Provides OpenTelemetry resource providers that populate container, host, operating system, process,
and Java runtime attributes.

## Quickstart

### Add these dependencies to your project

Replace `OPENTELEMETRY_VERSION` with the [latest release](https://central.sonatype.com/artifact/io.opentelemetry.instrumentation/opentelemetry-resources).

For Maven, add to your `pom.xml` dependencies:

```xml
<dependencies>
  <dependency>
    <groupId>io.opentelemetry.instrumentation</groupId>
    <artifactId>opentelemetry-resources</artifactId>
    <version>OPENTELEMETRY_VERSION</version>
  </dependency>
</dependencies>
```

For Gradle, add to your dependencies:

```kotlin
implementation("io.opentelemetry.instrumentation:opentelemetry-resources:OPENTELEMETRY_VERSION")
```

### Usage

With flat SDK configuration, autoconfiguration discovers the resource providers on the runtime
classpath. With declarative configuration, list the detectors you want to use. For example, to
enable the host detector:

```yaml
resource:
  detection/development:
    detectors:
      - host:
```

For manual SDK configuration, merge resources such as `HostResource.get()`
and `ProcessRuntimeResource.get()` into the resource supplied to your SDK.

## Populated attributes

### Container

Provider: `io.opentelemetry.instrumentation.resources.ContainerResource`

Specification: <https://github.com/open-telemetry/semantic-conventions/blob/main/docs/resource/container.md>

Included in [declarative config].

Implemented attributes:

- `container.id`

### Host

Provider: `io.opentelemetry.instrumentation.resources.HostResourceProvider`

Specification: <https://github.com/open-telemetry/semantic-conventions/blob/main/docs/resource/host.md>

Included in [declarative config].

Implemented attributes:

- `host.name`
- `host.arch`
- `host.id`

Host name detection uses `HOSTNAME`, falling back to `COMPUTERNAME`, without DNS resolution.
If neither environment variable has a nonblank value or access is denied, `host.name` is omitted.
Set `otel.resource.attributes=host.name=my-host` to supply a host name explicitly.

Host ID detection is enabled by default. With property-based configuration, local ID detection
is skipped when `otel.resource.attributes` supplies `host.id`. A host ID supplied by a cloud
provider bundled with the Java agent takes precedence over the locally detected ID.

For programmatic use, `HostResource.create(true)` includes host ID detection, while `HostResource.get()` omits it.

### Operating System

Provider: `io.opentelemetry.instrumentation.resources.OsResource`

Specification: <https://github.com/open-telemetry/semantic-conventions/blob/main/docs/resource/os.md>

Included in [declarative config].

Implemented attributes:

- `os.type`
- `os.description`

### Process

Implementation: `io.opentelemetry.instrumentation.resources.ProcessResource`

Specification: <https://github.com/open-telemetry/semantic-conventions/blob/main/docs/resource/process.md#process>

Included in [declarative config].

Implemented attributes:

- `process.pid`
- `process.executable.path` (note, we assume the `java` binary is located in the `bin` subfolder of `JAVA_HOME`)
- `process.command_args` (note this includes all system properties and arguments when running)
- `process.command_line` (note this includes all system properties and arguments when running)

`process.command_args` and `process.command_line` are not collected by default because they may
contain sensitive information. Enable collection by setting
`otel.instrumentation.resources.experimental.process-command-attributes.enabled=true`.
This setting applies only to property-based configuration. With declarative configuration, the
`process` resource detector does not collect `process.command_args` or `process.command_line`, and
there is currently no option to enable them.

### Java Runtime

Implementation: `io.opentelemetry.instrumentation.resources.ProcessRuntimeResource`

Specification: <https://github.com/open-telemetry/semantic-conventions/blob/main/docs/resource/process.md#process-runtimes>

Included in [declarative config].

Implemented attributes:

- `process.runtime.name`
- `process.runtime.version`
- `process.runtime.description`

## Platforms

This package currently does not run on Android. It has been verified on OpenJDK and should work on
other server JVM distributions but if you find any issues please let us know.

[declarative config]: https://github.com/open-telemetry/opentelemetry-specification/blob/main/specification/configuration/README.md#declarative-configuration
