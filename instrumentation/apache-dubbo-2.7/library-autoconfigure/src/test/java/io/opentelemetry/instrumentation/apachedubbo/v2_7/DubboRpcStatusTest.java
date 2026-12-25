/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.apachedubbo.v2_7;

import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.instrumentation.api.instrumenter.SpanStatusBuilder;
import io.opentelemetry.instrumentation.test.utils.GcUtils;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.time.Duration;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import org.apache.dubbo.rpc.AppResponse;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcInvocation;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockMakers;

class DubboRpcStatusTest {

  @Test
  void doesNotExtractStatusFromOrdinaryRpcFailure() {
    assertThat(DubboRpcStatus.getStatusCode(new AppResponse(new IllegalStateException()), null))
        .isNull();
  }

  @Test
  void extractsStatusFromDifferentClassLoaders() throws ReflectiveOperationException, IOException {
    Assumptions.assumeTrue(testLatestDeps(), "StatusRpcException requires Dubbo 3.x");

    Class<?> statusClass = Class.forName("org.apache.dubbo.rpc.TriRpcStatus");
    URL statusJar = statusClass.getProtectionDomain().getCodeSource().getLocation();
    try (URLClassLoader firstLoader = newStatusClassLoader(statusJar);
        URLClassLoader secondLoader = newStatusClassLoader(statusJar)) {
      for (URLClassLoader loader : new URLClassLoader[] {firstLoader, secondLoader}) {
        Class<?> isolatedStatusClass = loader.loadClass(statusClass.getName());
        assertThat(isolatedStatusClass).isNotSameAs(statusClass);
        Throwable exception = createStatusException(isolatedStatusClass);
        assertThat(exception.getClass().getClassLoader()).isSameAs(loader);

        assertThat(DubboRpcStatus.getStatusCode(null, new CompletionException(exception)))
            .isEqualTo("INVALID_ARGUMENT");
        assertThat(DubboRpcStatus.getStatusCode(new AppResponse(exception), null))
            .isEqualTo("INVALID_ARGUMENT");
      }
    }
  }

  @Test
  void releasesInstrumentationLoaderWhenDubboIsShared()
      throws ReflectiveOperationException, IOException, InterruptedException, TimeoutException {
    Assumptions.assumeTrue(testLatestDeps(), "StatusRpcException requires Dubbo 3.x");

    Throwable exception = createStatusException(Class.forName("org.apache.dubbo.rpc.TriRpcStatus"));
    GcUtils.awaitGc(extractStatusWithIsolatedInstrumentation(exception), Duration.ofSeconds(10));
  }

  @ParameterizedTest
  @ValueSource(strings = {"INVALID_ARGUMENT", "INTERNAL"})
  void extractsStatusFromExceptionSubclassForClientAndServer(String statusCode)
      throws ReflectiveOperationException {
    Assumptions.assumeTrue(testLatestDeps(), "StatusRpcException requires Dubbo 3.x");

    Class<?> exceptionClass = Class.forName("org.apache.dubbo.rpc.StatusRpcException");
    Throwable exception =
        mock(
            exceptionClass.asSubclass(Throwable.class),
            withSettings().mockMaker(MockMakers.SUBCLASS));
    assertThat(exception.getClass()).isNotEqualTo(exceptionClass);

    Class<?> statusClass = Class.forName("org.apache.dubbo.rpc.TriRpcStatus");
    Method getStatus = exceptionClass.getMethod("getStatus");
    when(getStatus.invoke(exception)).thenReturn(createStatus(statusClass, statusCode));

    assertThat(DubboRpcStatus.getStatusCode(null, exception)).isEqualTo(statusCode);

    DubboRequest request =
        DubboRequest.createForUnknownService(
            mock(RpcInvocation.class, withSettings().mockMaker(MockMakers.SUBCLASS)),
            "service/method",
            null);
    Result response = null;
    for (boolean isClient : new boolean[] {true, false}) {
      assertThat(new DubboRpcAttributesGetter(isClient).getErrorType(request, response, exception))
          .isEqualTo(isClient || "INTERNAL".equals(statusCode) ? statusCode : null);

      SpanStatusBuilder spanStatusBuilder =
          mock(SpanStatusBuilder.class, withSettings().mockMaker(MockMakers.SUBCLASS));
      new DubboRpcSpanStatusExtractor(isClient)
          .extract(spanStatusBuilder, request, response, exception);
      if (isClient || "INTERNAL".equals(statusCode)) {
        verify(spanStatusBuilder).setStatus(StatusCode.ERROR);
      } else {
        verifyNoInteractions(spanStatusBuilder);
      }
    }
  }

  private static Throwable createStatusException(Class<?> statusClass)
      throws ReflectiveOperationException {
    Object status = createStatus(statusClass, "INVALID_ARGUMENT");
    return (Throwable) statusClass.getMethod("asException").invoke(status);
  }

  private static Object createStatus(Class<?> statusClass, String name)
      throws ReflectiveOperationException {
    Class<?> codeClass = statusClass.getClassLoader().loadClass(statusClass.getName() + "$Code");
    Object code = codeClass.getField(name).get(null);
    return statusClass.getMethod("fromCode", codeClass).invoke(null, code);
  }

  private static WeakReference<ClassLoader> extractStatusWithIsolatedInstrumentation(
      Throwable exception) throws IOException, ReflectiveOperationException {
    String helperName = DubboRpcStatus.class.getName();
    URL instrumentation = DubboRpcStatus.class.getProtectionDomain().getCodeSource().getLocation();
    try (URLClassLoader loader =
        newClassLoader(
            instrumentation,
            name -> name.equals(helperName) || name.startsWith(helperName + "$"))) {
      Class<?> helper = loader.loadClass(helperName);
      assertThat(helper.getClassLoader()).isSameAs(loader);
      Method extract = helper.getDeclaredMethod("getStatusCode", Result.class, Throwable.class);
      extract.setAccessible(true);
      assertThat(extract.invoke(null, null, exception)).isEqualTo("INVALID_ARGUMENT");
      return new WeakReference<>(loader);
    }
  }

  private static URLClassLoader newStatusClassLoader(URL statusJar) {
    return newClassLoader(
        statusJar,
        name ->
            name.startsWith("org.apache.dubbo.rpc.TriRpcStatus")
                || name.equals("org.apache.dubbo.rpc.StatusRpcException"));
  }

  private static URLClassLoader newClassLoader(URL location, Predicate<String> loadLocally) {
    return new URLClassLoader(new URL[] {location}, DubboRpcStatusTest.class.getClassLoader()) {
      @Override
      protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
          if (loadLocally.test(name)) {
            Class<?> type = findLoadedClass(name);
            if (type == null) {
              type = findClass(name);
            }
            if (resolve) {
              resolveClass(type);
            }
            return type;
          }
          return super.loadClass(name, resolve);
        }
      }
    };
  }
}
