# Library Instrumentation for RxJava version 1.0

Provides a wrapper for tracing individual RxJava 1 `Observable` subscriptions with an OpenTelemetry
`Instrumenter`.

## Quickstart

### Add these dependencies to your project

Replace `OPENTELEMETRY_VERSION` with the version of the instrumentation you want to use.

For Maven, add to your `pom.xml` dependencies:

```xml
<dependency>
  <groupId>io.opentelemetry.instrumentation</groupId>
  <artifactId>opentelemetry-rxjava-1.0</artifactId>
  <version>OPENTELEMETRY_VERSION</version>
</dependency>
```

For Gradle, add to your dependencies:

```kotlin
implementation("io.opentelemetry.instrumentation:opentelemetry-rxjava-1.0:OPENTELEMETRY_VERSION")
```

### Usage

Wrap an existing `Observable` with `TracedOnSubscribe.perSubscription`, supplying your application's
`Instrumenter` and a request factory. The factory supplies a request for each subscription. Construct
the wrapper while the intended parent context is current:

```java
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.rxjava.v1_0.TracedOnSubscribe;
import rx.Observable;

public class RxJavaExample {
  public Observable<String> trace(
      Observable<String> source, Instrumenter<String, Void> instrumenter) {
    return Observable.create(
        TracedOnSubscribe.perSubscription(source, instrumenter, () -> "rxjava.operation"));
  }
}
```

The wrapper starts an operation for each subscription and ends it on completion, error, or
unsubscription. It makes the operation context current for source subscription and observer callbacks.
Adding the dependency alone does not instrument observables globally.
