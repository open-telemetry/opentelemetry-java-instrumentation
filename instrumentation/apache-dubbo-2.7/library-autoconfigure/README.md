# Library Instrumentation for Apache Dubbo version 2.7 and higher

Provides OpenTelemetry instrumentation for Apache Dubbo RPC clients and servers.

## Quickstart

### Add these dependencies to your project

Replace `OPENTELEMETRY_VERSION` with the version of the instrumentation you want to use.

For Maven, add to your `pom.xml` dependencies:

```xml
<dependency>
  <groupId>io.opentelemetry.instrumentation</groupId>
  <artifactId>opentelemetry-apache-dubbo-2.7</artifactId>
  <version>OPENTELEMETRY_VERSION</version>
</dependency>
```

For Gradle, add to your dependencies:

```kotlin
implementation("io.opentelemetry.instrumentation:opentelemetry-apache-dubbo-2.7:OPENTELEMETRY_VERSION")
```

### Automatic usage

Configure and register your OpenTelemetry SDK with `GlobalOpenTelemetry` before initializing Dubbo.
Dubbo discovers this library's filters through its SPI and activates them for consumers and providers
automatically. The filters use `GlobalOpenTelemetry.get()` to trace RPC calls and propagate context;
no explicit filter registration is needed.

### Manual usage

For a custom filter integration that uses an explicit `OpenTelemetry` instance, create the client and
server filters with `DubboTelemetry`:

```java
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.apachedubbo.v2_7.DubboTelemetry;
import org.apache.dubbo.rpc.Filter;

public class DubboExample {
  public void configure(OpenTelemetry openTelemetry) {
    DubboTelemetry telemetry = DubboTelemetry.create(openTelemetry);
    Filter clientFilter = telemetry.newClientFilter();
    Filter serverFilter = telemetry.newServerFilter();
    // Use these as delegates in your custom consumer and provider filters.
  }
}
```

Creating these filters does not register them with Dubbo. Your integration must register its custom
filters through Dubbo's filter SPI and disable the automatically activated OpenTelemetry filters to
avoid tracing the same invocation twice.
