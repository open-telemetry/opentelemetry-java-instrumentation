# Library Instrumentation for Project Reactor version 3.1 and higher

Provides OpenTelemetry instrumentation for [Project Reactor](https://projectreactor.io/), enabling
context propagation through Reactor's execution model.

## Quickstart

### Add these dependencies to your project

Replace `OPENTELEMETRY_VERSION` with the [latest release](https://central.sonatype.com/artifact/io.opentelemetry.instrumentation/opentelemetry-reactor-3.1).

For Maven, add to your `pom.xml` dependencies:

```xml
<dependencies>
  <dependency>
    <groupId>io.opentelemetry.instrumentation</groupId>
    <artifactId>opentelemetry-reactor-3.1</artifactId>
    <version>OPENTELEMETRY_VERSION</version>
  </dependency>
</dependencies>
```

For Gradle, add to your dependencies:

```kotlin
implementation("io.opentelemetry.instrumentation:opentelemetry-reactor-3.1:OPENTELEMETRY_VERSION")
```

### Usage

```java
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.reactor.v3_1.ContextPropagationOperator;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;

public class ReactorExample {
  public static void main(String[] args) {
    ContextPropagationOperator contextPropagationOperator = ContextPropagationOperator.create();
    contextPropagationOperator.registerOnEachOperator();

    Mono<String> mono = Mono.just("Hello, World!");
    Flux<String> flux = Flux.just("Hello", "World");
    ...
  }
}
```

### Opt out of subscription context capture

Use `withoutSubscriptionContextCapture` when callbacks should run with the OpenTelemetry context
active when a signal arrives instead of the context active at subscription time. Place the callback
upstream of `contextWrite`.

This does not prevent downstream operators from retaining the subscription-time context.

```java
flux.doOnNext(this::handleValue)
    .contextWrite(ContextPropagationOperator::withoutSubscriptionContextCapture);
```

On Reactor versions before 3.4, use `subscriberContext` instead of `contextWrite`.

### Run a callback with the root context

Store `Context.root()` to clear the active OpenTelemetry context for wrapped callbacks that see
the updated Reactor context. Put the callback upstream of `contextWrite`:

```java
flux.doOnNext(this::handleValue)
    .contextWrite(reactorContext ->
        ContextPropagationOperator.storeOpenTelemetryContext(
            reactorContext, io.opentelemetry.context.Context.root()));
```
