/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.benchmark.webflux;

import static java.lang.invoke.MethodType.methodType;

import io.micrometer.context.ContextRegistry;
import io.micrometer.context.ContextSnapshot;
import io.micrometer.context.ContextSnapshotFactory;
import io.micrometer.context.ThreadLocalAccessor;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import org.reactivestreams.Publisher;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;
import reactor.core.Fuseable;
import reactor.core.Scannable;
import reactor.core.publisher.Hooks;
import reactor.core.publisher.Operators;
import reactor.core.scheduler.Schedulers;
import reactor.util.context.Context;
import reactor.util.context.ContextView;

final class ReactorExperiment {
  static final String MODE = System.getProperty("benchmark.reactor.experiment", "");
  private static final String OBSERVATION = "micrometer.observation";
  private static final ContextRegistry REGISTRY = ContextRegistry.getInstance();

  private static Function<? super Publisher<Object>, ? extends Publisher<Object>> replacement;
  private static volatile boolean ready;

  static void beforeStartup() throws ReflectiveOperationException {
    switch (MODE) {
      case "", "baseline", "no-observation" -> {}
      case "pass-through" ->
          replaceLift(
              Operators.lift(
                  ReactorExperiment::eligible, (publisher, sub) -> new PassThrough(sub)));
      case "no-agent-scheduler" -> {
        String key = schedulerKey();
        if (key == null) {
          throw new IllegalStateException("The agent scheduler hook is not installed");
        }
        Schedulers.resetOnScheduleHook(key);
      }
      case "transparent-lift" -> replaceLift(transparentLift(requireAgentLift()));
      case "compact-scopes" -> {
        Field field = snapshotFactoryField();
        field.set(null, new CompactScopeFactory((ContextSnapshotFactory) field.get(null)));
      }
      default -> throw new IllegalArgumentException("Invalid Reactor experiment: " + MODE);
    }
  }

  static void afterStartup() {
    if (MODE.equals("no-observation") && !REGISTRY.removeThreadLocalAccessor(OBSERVATION)) {
      throw new IllegalStateException("The observation ThreadLocal accessor was not registered");
    }
    ready = true;
  }

  static boolean isReady() {
    return ready;
  }

  static State state() throws ReflectiveOperationException {
    String key = agentLiftKey();
    List<String> accessors =
        REGISTRY.getThreadLocalAccessors().stream().map(a -> a.key().toString()).toList();
    return new State(
        MODE,
        key != null,
        replacement != null && replacement == operatorHooks().get(key),
        schedulerKey() != null,
        Hooks.isAutomaticContextPropagationEnabled(),
        MODE.equals("compact-scopes")
            && snapshotFactoryField().get(null) instanceof CompactScopeFactory
            && accessors.size() <= 2,
        accessors);
  }

  private static void replaceLift(
      Function<? super Publisher<Object>, ? extends Publisher<Object>> hook)
      throws ReflectiveOperationException {
    Hooks.onEachOperator(requireAgentLift(), hook);
    replacement = hook;
  }

  private static String requireAgentLift() throws ReflectiveOperationException {
    String key = agentLiftKey();
    if (key == null) {
      throw new IllegalStateException("The agent's Reactor lift is not installed");
    }
    return key;
  }

  private static String agentLiftKey() throws ReflectiveOperationException {
    return findKey(operatorHooks(), ".reactor.v3_1.TracingSubscriber");
  }

  private static Map<?, ?> operatorHooks() throws ReflectiveOperationException {
    var method = Hooks.class.getDeclaredMethod("getOnEachOperatorHooks");
    method.setAccessible(true);
    return (Map<?, ?>) method.invoke(null);
  }

  private static String schedulerKey() throws ReflectiveOperationException {
    var field = Schedulers.class.getDeclaredField("onScheduleHooks");
    field.setAccessible(true);
    return findKey(
        (Map<?, ?>) field.get(null), ".reactor.v3_1.ContextPropagationOperator$RunnableWrapper");
  }

  private static String findKey(Map<?, ?> hooks, String suffix) {
    return hooks.keySet().stream()
        .map(Object::toString)
        .filter(key -> key.endsWith(suffix))
        .findFirst()
        .orElse(null);
  }

  private static boolean eligible(Scannable publisher) {
    return !(publisher instanceof Fuseable.ScalarCallable);
  }

  @SuppressWarnings("unchecked")
  private static Function<Publisher<Object>, Publisher<Object>> transparentLift(String agentLift)
      throws ReflectiveOperationException {
    if (!Hooks.isAutomaticContextPropagationEnabled()) {
      throw new IllegalStateException("The transparent lift requires automatic propagation");
    }
    Object stockLift = operatorHooks().get(agentLift);
    Class<?> lift = stockLift.getClass();
    if (!lift.getName().equals("reactor.core.publisher.Operators$LiftFunction")) {
      throw new IllegalStateException("Unexpected installed lift: " + lift);
    }
    // The real lifter lives in the agent's isolated loader. Use the instance already
    // captured by Reactor rather than recreating the agent helper in the application loader.
    Object effective = readField(stockLift, "lifter");
    var captures =
        Arrays.stream(effective.getClass().getDeclaredFields())
            .filter(field -> field.getType() == BiFunction.class)
            .toList();
    if (captures.size() != 1) {
      throw new IllegalStateException("Expected one captured lifter in " + effective.getClass());
    }
    Object captured = readField(effective, captures.getFirst().getName());
    if (!captured
        .getClass()
        .getName()
        .endsWith(".reactor.v3_1.ContextPropagationOperator$Lifter")) {
      throw new IllegalStateException("Unexpected captured lifter: " + captured.getClass());
    }
    var original = (BiFunction<Scannable, CoreSubscriber<Object>, CoreSubscriber<Object>>) captured;
    ClassLoader loader = Operators.class.getClassLoader();
    var support = Class.forName("reactor.core.publisher.ContextPropagationSupport", false, loader);
    var shouldWrap =
        MethodHandles.privateLookupIn(support, MethodHandles.lookup())
            .findStatic(support, "shouldWrapPublisher", methodType(boolean.class, Publisher.class));
    var restore =
        MethodHandles.privateLookupIn(Operators.class, MethodHandles.lookup())
            .findStatic(
                Operators.class,
                "restoreContextOnSubscriber",
                methodType(CoreSubscriber.class, Publisher.class, CoreSubscriber.class));
    // Keep Reactor's lift and fusion selection, and keep both restoration guards for custom
    // sources.
    // Only the extra restore on the downstream side of internal publishers is omitted.
    var constructor = lift.getDeclaredConstructor(Predicate.class, BiFunction.class, String.class);
    constructor.setAccessible(true);
    BiFunction<Publisher<Object>, CoreSubscriber<Object>, CoreSubscriber<Object>> lifter =
        (pub, sub) -> transparentSubscriber(pub, sub, shouldWrap, restore, original);
    return (Function<Publisher<Object>, Publisher<Object>>)
        constructor.newInstance(readField(stockLift, "filter"), lifter, "transparent-otel-lift");
  }

  private static Object readField(Object owner, String name) throws ReflectiveOperationException {
    Field field = owner.getClass().getDeclaredField(name);
    field.setAccessible(true);
    return field.get(owner);
  }

  @SuppressWarnings("unchecked")
  private static CoreSubscriber<Object> transparentSubscriber(
      Publisher<Object> pub,
      CoreSubscriber<Object> sub,
      MethodHandle shouldWrap,
      MethodHandle restore,
      BiFunction<Scannable, CoreSubscriber<Object>, CoreSubscriber<Object>> original) {
    try {
      boolean wrap = (boolean) shouldWrap.invokeExact(pub);
      CoreSubscriber<Object> downstream =
          wrap ? (CoreSubscriber<Object>) restore.invokeExact(pub, sub) : sub;
      CoreSubscriber<Object> tracing = original.apply(Scannable.from(pub), downstream);
      return wrap ? (CoreSubscriber<Object>) restore.invokeExact(pub, tracing) : tracing;
    } catch (RuntimeException | Error e) {
      throw e;
    } catch (Throwable t) {
      throw new IllegalStateException("Could not build transparent Reactor subscriber", t);
    }
  }

  private static Field snapshotFactoryField() throws ReflectiveOperationException {
    var field =
        Class.forName("reactor.core.publisher.ContextPropagation")
            .getDeclaredField("globalContextSnapshotFactory");
    field.setAccessible(true);
    return field;
  }

  record State(
      String mode,
      boolean agentLift,
      boolean replacementLift,
      boolean agentScheduler,
      boolean automatic,
      boolean compactScopes,
      List<String> accessors) {}

  private static final class PassThrough implements CoreSubscriber<Object> {
    private final CoreSubscriber<? super Object> delegate;
    private final Context context;

    PassThrough(CoreSubscriber<? super Object> delegate) {
      this.delegate = delegate;
      this.context = delegate.currentContext();
    }

    @Override
    public Context currentContext() {
      return context;
    }

    @Override
    public void onSubscribe(Subscription subscription) {
      delegate.onSubscribe(subscription);
    }

    @Override
    public void onNext(Object value) {
      delegate.onNext(value);
    }

    @Override
    public void onError(Throwable error) {
      delegate.onError(error);
    }

    @Override
    public void onComplete() {
      delegate.onComplete();
    }
  }

  private record CompactScopeFactory(ContextSnapshotFactory delegate)
      implements ContextSnapshotFactory {
    @Override
    public ContextSnapshot captureAll(Object... contexts) {
      return delegate.captureAll(contexts);
    }

    @Override
    public ContextSnapshot captureFrom(Object... contexts) {
      return delegate.captureFrom(contexts);
    }

    @Override
    public <C> ContextSnapshot.Scope setThreadLocalsFrom(Object source, String... keys) {
      if (!(source instanceof ContextView context) || (keys != null && keys.length != 0)) {
        return delegate.setThreadLocalsFrom(source, keys);
      }
      var iterator = REGISTRY.getThreadLocalAccessors().iterator();
      if (!iterator.hasNext()) {
        return delegate.setThreadLocalsFrom(source, keys);
      }
      ThreadLocalAccessor<?> first = iterator.next();
      ThreadLocalAccessor<?> second = iterator.hasNext() ? iterator.next() : null;
      if (iterator.hasNext()) {
        return delegate.setThreadLocalsFrom(source, keys);
      }
      Object firstKey = first.key();
      Object firstBefore = set(first, context.getOrDefault(firstKey, null));
      Object secondKey = second == null ? null : second.key();
      Object secondBefore =
          second == null ? null : set(second, context.getOrDefault(secondKey, null));
      return new CompactScope(firstKey, firstBefore, secondKey, secondBefore);
    }
  }

  @SuppressWarnings("unchecked")
  private static <T> Object set(ThreadLocalAccessor<T> accessor, Object value) {
    Object before = accessor.getValue();
    if (value == null) {
      accessor.setValue();
    } else {
      accessor.setValue((T) value);
    }
    return before;
  }

  private record CompactScope(
      Object firstKey, Object firstBefore, Object secondKey, Object secondBefore)
      implements ContextSnapshot.Scope {
    @Override
    public void close() {
      var accessors = REGISTRY.getThreadLocalAccessors();
      for (int i = accessors.size() - 1; i >= 0; --i) {
        var accessor = accessors.get(i);
        Object key = accessor.key();
        if (key.equals(secondKey)) {
          restore(accessor, secondBefore);
        } else if (key.equals(firstKey)) {
          restore(accessor, firstBefore);
        }
      }
    }
  }

  @SuppressWarnings("unchecked")
  private static <T> void restore(ThreadLocalAccessor<T> accessor, Object previous) {
    if (previous == null) {
      accessor.restore();
    } else {
      accessor.restore((T) previous);
    }
  }

  private ReactorExperiment() {}
}
