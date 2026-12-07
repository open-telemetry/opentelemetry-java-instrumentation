/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.LISTENABLE_FUTURE_REQUEST_STATE;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.associateResponseFuture;

import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nullable;
import org.asynchttpclient.ListenableFuture;
import org.asynchttpclient.netty.NettyResponseFuture;

final class ListenableFutureConversion {

  private static final ScopedThreadValue<FutureConversionState> currentFutureConversion =
      new ScopedThreadValue<>();

  @Nullable
  static FutureConversionState onEnter(ListenableFuture<?> future) {
    FutureConversionState state =
        new FutureConversionState(LISTENABLE_FUTURE_REQUEST_STATE.get(future));
    state.previous = currentFutureConversion.set(state);
    return state;
  }

  static void onExit(
      ListenableFuture<?> future,
      @Nullable FutureConversionState state,
      @Nullable CompletableFuture<?> result,
      @Nullable Throwable throwable) {
    if (state == null) {
      return;
    }
    currentFutureConversion.restore(state.previous);
    if (throwable != null || result == null) {
      return;
    }

    NettyResponseFuture<?> nativeFuture = state.find(result);
    if (nativeFuture != null && state.requestState != null) {
      if (LISTENABLE_FUTURE_REQUEST_STATE.get(future) == state.requestState) {
        LISTENABLE_FUTURE_REQUEST_STATE.set(future, null);
      }
      associateResponseFuture(nativeFuture, state.requestState);
    }
    if (state.previous != null) {
      state.copyMatching(result, state.previous);
    }
  }

  static void recordNativeFutureConversion(
      NettyResponseFuture<?> future, CompletableFuture<?> completionFuture) {
    FutureConversionState state = currentFutureConversion.get();
    if (state != null) {
      state.add(future, completionFuture);
    }
  }

  public static class FutureConversionState {
    @Nullable private final AsyncHandlerRequestState<RequestContext> requestState;
    private final List<NativeFutureConversion> conversions = new ArrayList<>();
    @Nullable private FutureConversionState previous;

    private FutureConversionState(@Nullable AsyncHandlerRequestState<RequestContext> requestState) {
      this.requestState = requestState;
    }

    private void add(NettyResponseFuture<?> future, CompletableFuture<?> completionFuture) {
      conversions.add(new NativeFutureConversion(future, completionFuture));
    }

    @Nullable
    private NettyResponseFuture<?> find(CompletableFuture<?> completionFuture) {
      NettyResponseFuture<?> found = null;
      for (NativeFutureConversion conversion : conversions) {
        if (conversion.completionFuture == completionFuture) {
          if (found != null && found != conversion.future) {
            return null;
          }
          found = conversion.future;
        }
      }
      return found;
    }

    private void copyMatching(CompletableFuture<?> completionFuture, FutureConversionState target) {
      for (NativeFutureConversion conversion : conversions) {
        if (conversion.completionFuture == completionFuture) {
          target.add(conversion.future, completionFuture);
        }
      }
    }
  }

  private static class NativeFutureConversion {
    private final NettyResponseFuture<?> future;
    private final CompletableFuture<?> completionFuture;

    private NativeFutureConversion(
        NettyResponseFuture<?> future, CompletableFuture<?> completionFuture) {
      this.future = future;
      this.completionFuture = completionFuture;
    }
  }

  private ListenableFutureConversion() {}
}
