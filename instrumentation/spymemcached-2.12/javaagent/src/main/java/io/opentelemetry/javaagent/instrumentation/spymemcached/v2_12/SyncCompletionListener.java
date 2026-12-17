/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spymemcached.v2_12;

import static io.opentelemetry.javaagent.instrumentation.spymemcached.v2_12.SpymemcachedSingletons.instrumenter;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import java.util.concurrent.ExecutionException;
import java.util.logging.Logger;
import javax.annotation.Nullable;
import net.spy.memcached.ops.OperationException;

public class SyncCompletionListener extends CompletionListener<Void> {

  private static final Logger logger = Logger.getLogger(SyncCompletionListener.class.getName());

  @Nullable
  public static SyncCompletionListener create(Context parentContext, SpymemcachedRequest request) {
    if (!instrumenter().shouldStart(parentContext, request)) {
      return null;
    }
    return new SyncCompletionListener(parentContext, request);
  }

  private SyncCompletionListener(Context parentContext, SpymemcachedRequest request) {
    super(parentContext, request);
  }

  @Override
  public void done(@Nullable Throwable thrown) {
    // mutateWithDefault wraps the failed add's ExecutionException without exposing its future.
    Throwable cause =
        thrown != null && thrown.getClass() == RuntimeException.class ? thrown.getCause() : null;
    Throwable failure = cause instanceof ExecutionException ? cause.getCause() : null;
    end(
        failure instanceof OperationException ? ((OperationException) failure).getType() : null,
        thrown);
  }

  @Override
  protected void processResult(Span span, Void future) {
    logger.severe("processResult was called on SyncCompletionListener. This should never happen.");
  }
}
