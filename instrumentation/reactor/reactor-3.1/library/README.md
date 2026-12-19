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

### Explicit context and subscription capture

Wrapped callbacks use the OpenTelemetry context stored in their Reactor context. Storing
`Context.root()` clears the active context for those callbacks. With no stored context, the hooks
capture the subscription context by default. An implicitly captured root leaves the signal-time
context unchanged. To leave the signal-time context unchanged even when subscribing under an
active context, disable subscription capture for those callbacks.

Place the callback upstream of `contextWrite` so it sees the updated Reactor context. This does
not set the context for downstream callbacks that do not see the update.

```java
// Run handleValue with the root OpenTelemetry context.
flux.doOnNext(this::handleValue)
    .contextWrite(reactorContext ->
        ContextPropagationOperator.storeOpenTelemetryContext(
            reactorContext, io.opentelemetry.context.Context.root()));

// Run handleValue with the signal-time context, without capturing the subscription context.
flux.doOnNext(this::handleValue)
    .contextWrite(ContextPropagationOperator::withoutSubscriptionContextCapture);
```

On Reactor versions before 3.4, use `subscriberContext` in place of `contextWrite`. If you merge
Reactor contexts with `putAll`, the context passed to `putAll` takes precedence when both specify
an explicit OpenTelemetry context or a no-capture choice.
