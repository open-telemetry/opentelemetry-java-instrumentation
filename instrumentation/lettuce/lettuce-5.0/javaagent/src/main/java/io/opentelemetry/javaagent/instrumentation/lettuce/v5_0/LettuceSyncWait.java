/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.lettuce.v5_0;

import io.lettuce.core.RedisCommandTimeoutException;
import io.lettuce.core.protocol.AsyncCommand;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import javax.annotation.Nullable;

/**
 * Tracks a thread that is blocked in {@code awaitOrCancel} until a command completes.
 *
 * <p>When that wait times out, Lettuce cancels the command and throws {@link
 * RedisCommandTimeoutException} only to the caller, so the command itself completes with a {@code
 * CancellationException} that looks the same as a cancellation requested by the application. The
 * command's completion callback runs on another thread and can run before or after the wait ends,
 * so the outcome of the wait is handed over through a future.
 */
public final class LettuceSyncWait {
  // not cleared since commands aren't reused, and once the wait has ended this no longer references
  // the completion callback, which references the command
  private static final VirtualField<AsyncCommand<?, ?, ?>, LettuceSyncWait> SYNC_WAIT =
      VirtualField.find(AsyncCommand.class, LettuceSyncWait.class);

  // completed with null when the wait ended for any reason other than a timeout
  private final CompletableFuture<Throwable> timeout = new CompletableFuture<>();

  public static LettuceSyncWait start(AsyncCommand<?, ?, ?> command) {
    LettuceSyncWait wait = new LettuceSyncWait();
    SYNC_WAIT.set(command, wait);
    return wait;
  }

  @Nullable
  static LettuceSyncWait get(AsyncCommand<?, ?, ?> command) {
    return SYNC_WAIT.get(command);
  }

  public void end(@Nullable Throwable throwable) {
    timeout.complete(throwable instanceof RedisCommandTimeoutException ? throwable : null);
  }

  /**
   * Runs the action once the wait has ended, passing the timeout or null if it did not time out.
   */
  void onEnd(Consumer<Throwable> action) {
    timeout.thenAccept(action);
  }

  private LettuceSyncWait() {}
}
