# Library Instrumentation for RxJava versions 3.0.0 through 3.1.0

Provides OpenTelemetry context propagation for RxJava. For RxJava 3.1.1 and higher, use
[opentelemetry-rxjava-3.1.1](../../rxjava-3.1.1/library/README.md) instead.

## Quickstart

### Add these dependencies to your project

Replace `OPENTELEMETRY_VERSION` with the [latest release](https://central.sonatype.com/artifact/io.opentelemetry.instrumentation/opentelemetry-rxjava-3.0).

For Maven, add to your `pom.xml` dependencies:

```xml
<dependencies>
  <dependency>
    <groupId>io.opentelemetry.instrumentation</groupId>
    <artifactId>opentelemetry-rxjava-3.0</artifactId>
    <version>OPENTELEMETRY_VERSION</version>
  </dependency>
</dependencies>
```

For Gradle, add to your dependencies:

```kotlin
implementation("io.opentelemetry.instrumentation:opentelemetry-rxjava-3.0:OPENTELEMETRY_VERSION")
```

### Usage

Call `TracingAssembly.enable()` once during application startup, before using RxJava. Adding the
dependency alone does not enable instrumentation.

```java
import io.opentelemetry.instrumentation.rxjava.v3_0.TracingAssembly;
import io.reactivex.rxjava3.core.Observable;

public class RxJavaExample {
  public static void main(String[] args) {
    TracingAssembly tracingAssembly = TracingAssembly.create();
    tracingAssembly.enable();

    Observable.just("Hello", "World").subscribe(System.out::println);
  }
}
```

Instrumentation installs global RxJava plugin hooks to propagate the current OpenTelemetry context
through subscriptions, observer callbacks, and scheduled work. Call `tracingAssembly.disable()` if
you need to remove those hooks and restore the previous handlers.
