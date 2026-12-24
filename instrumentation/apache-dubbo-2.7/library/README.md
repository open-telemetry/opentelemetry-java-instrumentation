# Library Instrumentation for Apache Dubbo version 2.7 and higher

Use this artifact to install tracing filters explicitly with your own `OpenTelemetry` instance.
For automatic filter activation, use the [autoconfigure artifact](../library-autoconfigure).

## Quickstart

Replace `OPENTELEMETRY_VERSION` with the [latest release](https://central.sonatype.com/artifact/io.opentelemetry.instrumentation/opentelemetry-apache-dubbo-2.7).

For Maven, add to your `pom.xml` dependencies:

```xml
<dependencies>
  <dependency>
    <groupId>io.opentelemetry.instrumentation</groupId>
    <artifactId>opentelemetry-apache-dubbo-2.7</artifactId>
    <version>OPENTELEMETRY_VERSION</version>
  </dependency>
</dependencies>
```

For Gradle, add to your dependencies:

```kotlin
implementation("io.opentelemetry.instrumentation:opentelemetry-apache-dubbo-2.7:OPENTELEMETRY_VERSION")
```

### Register the tracing filters

Dubbo registers filter classes, so wrap the `Filter` that `DubboTelemetry` returns:

```java
public final class ClientFilterExtension implements Filter {
  static volatile Filter delegate;

  @Override
  public Result invoke(Invoker<?> invoker, Invocation invocation) {
    return delegate.invoke(invoker, invocation);
  }
}
```

Register the wrapper in `META-INF/services/org.apache.dubbo.rpc.Filter` using its fully qualified
class name:

```text
otelClient=com.example.ClientFilterExtension
```

Initialize the wrapper and select the filter before creating consumers:

```java
ClientFilterExtension.delegate = DubboTelemetry.create(openTelemetry).newClientFilter();
referenceConfig.setFilter("otelClient");
```

For providers, wrap `newServerFilter()` and use `@Activate` with an application-defined service
parameter:

```java
@Activate(group = "provider", value = "example.otel.tracing", order = -1)
public final class ServerFilterExtension implements Filter {
  static volatile Filter delegate;

  @Override
  public Result invoke(Invoker<?> invoker, Invocation invocation) {
    return delegate.invoke(invoker, invocation);
  }
}
```

Add the provider wrapper to `META-INF/services/org.apache.dubbo.rpc.Filter`:

```text
otelServer=com.example.ServerFilterExtension
```

Initialize the delegate and add the parameter to each service you want to trace before exporting it:

```java
ServerFilterExtension.delegate = DubboTelemetry.create(openTelemetry).newServerFilter();
serviceConfig.setParameters(Collections.singletonMap("example.otel.tracing", "true"));
```

Do not list the wrapper in `ServiceConfig.setFilter(...)`. Dubbo orders the activated wrapper after
its RPC context filter and before its concurrency limit filter, so tracing includes rejected calls.
