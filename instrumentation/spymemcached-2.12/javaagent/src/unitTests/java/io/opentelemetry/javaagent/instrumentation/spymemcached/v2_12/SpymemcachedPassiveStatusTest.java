/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spymemcached.v2_12;

import static io.opentelemetry.semconv.DbAttributes.DB_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static java.util.Collections.emptyList;
import static java.util.Collections.emptyMap;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.DbClientAttributesExtractor;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeoutException;
import net.spy.memcached.MemcachedConnection;
import net.spy.memcached.internal.BulkGetFuture;
import net.spy.memcached.internal.GetFuture;
import net.spy.memcached.internal.OperationFuture;
import net.spy.memcached.ops.Operation;
import net.spy.memcached.ops.OperationException;
import net.spy.memcached.ops.OperationStatus;
import net.spy.memcached.ops.StatusCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class SpymemcachedPassiveStatusTest {

  private final SpymemcachedAttributesGetter getter = new SpymemcachedAttributesGetter();
  private final ExecutorService executor = Executors.newSingleThreadExecutor();

  @AfterEach
  void shutdownExecutor() throws InterruptedException {
    executor.shutdownNow();
    assertThat(executor.awaitTermination(1, SECONDS)).isTrue();
  }

  @Test
  void pendingFuturesHaveNoResponseStatusAndExtractionDoesNotWait()
      throws ExecutionException, InterruptedException, TimeoutException {
    CountDownLatch latch = new CountDownLatch(1);
    Object[] futures = {
      operationFuture(latch),
      getFuture(latch),
      new BulkGetFuture<>(emptyMap(), emptyList(), latch, executor)
    };

    for (Object future : futures) {
      Future<String> result =
          executor.submit(() -> {
            assertThat(getter.getErrorType(null, future, null)).isNull();
            return getter.getDbResponseStatusCode(null, future, null);
          });

      assertThat(result.get(1, SECONDS)).isNull();
      assertThat(latch.getCount()).isEqualTo(1);
      if (future instanceof BulkGetFuture) {
        assertThat(((BulkGetFuture<?>) future).isTimeout()).isFalse();
      }
    }
  }

  @Test
  void extractionPreservesAnExistingInterrupt()
      throws ExecutionException, InterruptedException, TimeoutException {
    CountDownLatch latch = new CountDownLatch(1);
    Object[] futures = {
      operationFuture(latch),
      getFuture(latch),
      new BulkGetFuture<>(emptyMap(), emptyList(), latch, executor)
    };

    for (Object future : futures) {
      Future<String> result =
          executor.submit(() -> {
            Thread.currentThread().interrupt();
            try {
              String statusCode = getter.getDbResponseStatusCode(null, future, null);
              assertThat(getter.getErrorType(null, future, null)).isNull();
              assertThat(Thread.currentThread().isInterrupted()).isTrue();
              return statusCode;
            } finally {
              Thread.interrupted();
            }
          });

      assertThat(result.get(1, SECONDS)).isNull();
      assertThat(latch.getCount()).isEqualTo(1);
      if (future instanceof BulkGetFuture) {
        assertThat(((BulkGetFuture<?>) future).isTimeout()).isFalse();
      }
    }
  }

  @Test
  void cancelledBulkFutureDoesNotReportItsExpectedStatus() {
    BulkGetFuture<?> future =
        new BulkGetFuture<>(emptyMap(), emptyList(), new CountDownLatch(1), executor);
    future.cancel(false);

    assertThat(getter.getDbResponseStatusCode(null, future, null)).isNull();
    assertThat(getter.getErrorType(null, future, null)).isNull();
    assertThat(future.isCancelled()).isTrue();
    assertThat(future.isTimeout()).isFalse();
  }

  @Test
  void errorTypeDoesNotCallPublicResponseStatusGetter() {
    SpymemcachedAttributesGetter getterSpy = spy(getter);
    doReturn(StatusCode.ERR_NOT_FOUND.name())
        .when(getterSpy)
        .getDbResponseStatusCode(null, null, null);

    assertThat(getterSpy.getErrorType(null, null, null)).isNull();
    verify(getterSpy, never()).getDbResponseStatusCode(null, null, null);
  }

  @ParameterizedTest
  @EnumSource(
      value = StatusCode.class,
      names = {"SUCCESS", "ERR_NOT_FOUND", "ERR_EXISTS", "ERR_NOT_STORED"})
  void successfulAndPassiveStatusesAreNotClassifiedAsErrors(StatusCode statusCode) {
    OperationStatus status =
        new OperationStatus(statusCode == StatusCode.SUCCESS, statusCode.name(), statusCode);
    GetFuture<Object> future = getFuture(new CountDownLatch(0));
    SpymemcachedSingletons.captureResponseStatus(future, status);

    assertThat(getter.getDbResponseStatusCode(null, future, null)).isEqualTo(statusCode.name());
    assertThat(getter.getErrorType(null, future, null)).isNull();
    AttributesBuilder attributes = Attributes.builder();
    SpymemcachedRequest request =
        SpymemcachedRequest.create(mock(MemcachedConnection.class), "asyncGet");
    DbClientAttributesExtractor.create(getter)
        .onEnd(attributes, Context.root(), request, future, null);
    assertThat(attributes.build().get(DB_RESPONSE_STATUS_CODE)).isEqualTo(statusCode.name());
    assertThat(attributes.build().get(ERROR_TYPE)).isNull();
  }

  @Test
  void capturedCancelledStatusIsAResponseStatus() {
    GetFuture<Object> future = getFuture(new CountDownLatch(0));
    SpymemcachedSingletons.captureResponseStatus(
        future, new OperationStatus(false, "cancelled", StatusCode.CANCELLED));

    assertThat(getter.getDbResponseStatusCode(null, future, null)).isEqualTo("CANCELLED");
    assertThat(getter.getErrorType(null, future, null)).isNull();
  }

  @Test
  void cancelledFutureReportsCapturedStatusWithoutAnError() {
    GetFuture<Object> future = getFuture(new CountDownLatch(0));
    Operation operation = mock(Operation.class);
    when(operation.isCancelled()).thenReturn(true);
    future.setOperation(operation);
    SpymemcachedSingletons.captureResponseStatus(
        future, new OperationStatus(false, "cancelled", StatusCode.CANCELLED));

    assertThat(future.isCancelled()).isTrue();
    assertThat(getter.getDbResponseStatusCode(null, future, null)).isEqualTo("CANCELLED");
    assertThat(getter.getErrorType(null, future, null)).isNull();
  }

  @Test
  void responseStatusSurvivesResultRetrievalFailureWithoutReplacingErrorType()
      throws InterruptedException {
    OperationStatus status = new OperationStatus(false, "too large", StatusCode.ERR_2BIG);
    GetFuture<Object> future = getFuture(new CountDownLatch(0));
    CompletableFuture<Object> result = new CompletableFuture<>();
    result.completeExceptionally(new IllegalStateException("result retrieval failed"));
    future.set(result, status);
    SpymemcachedSingletons.captureResponseStatus(future, status);

    Throwable retrievalError = catchThrowable(future::get);

    assertThat(retrievalError).isInstanceOf(ExecutionException.class);
    assertThat(retrievalError).hasCauseInstanceOf(IllegalStateException.class);
    assertThat(getter.getDbResponseStatusCode(null, future, retrievalError)).isEqualTo("ERR_2BIG");
    assertThat(getter.getErrorType(null, future, retrievalError))
        .isEqualTo(ExecutionException.class.getName());
    assertThat(getter.getErrorType(null, future, new OperationException())).isEqualTo("ERR_2BIG");
  }

  @Test
  void bulkFutureReportsCapturedErrorStatus() {
    BulkGetFuture<?> future =
        new BulkGetFuture<>(emptyMap(), emptyList(), new CountDownLatch(1), executor);
    OperationStatus status = new OperationStatus(false, "too large", StatusCode.ERR_2BIG);
    SpymemcachedSingletons.captureResponseStatus(future, status);

    assertThat(getter.getDbResponseStatusCode(null, future, null)).isEqualTo("ERR_2BIG");
    assertThat(getter.getErrorType(null, future, null)).isEqualTo("ERR_2BIG");
  }

  private OperationFuture<Boolean> operationFuture(CountDownLatch latch) {
    OperationFuture<Boolean> future = new OperationFuture<>("key", latch, 1, executor);
    future.setOperation(mock(Operation.class));
    return future;
  }

  private GetFuture<Object> getFuture(CountDownLatch latch) {
    GetFuture<Object> future = new GetFuture<>(latch, 1, "key", executor);
    future.setOperation(mock(Operation.class));
    return future;
  }
}
