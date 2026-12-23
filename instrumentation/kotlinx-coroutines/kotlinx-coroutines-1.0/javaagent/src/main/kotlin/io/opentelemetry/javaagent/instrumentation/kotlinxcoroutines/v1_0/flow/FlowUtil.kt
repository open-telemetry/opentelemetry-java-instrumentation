/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kotlinxcoroutines.v1_0.flow

import io.opentelemetry.context.Context
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onCompletion
import java.util.concurrent.atomic.AtomicBoolean

fun <REQUEST, RESPONSE, T> onComplete(
  flow: Flow<T>,
  instrumenter: Instrumenter<REQUEST, RESPONSE>,
  context: Context,
  request: REQUEST & Any,
): Flow<T> {
  val ended = AtomicBoolean()
  return flow.onCompletion { cause: Throwable? ->
    if (ended.compareAndSet(false, true)) {
      instrumenter.end(context, request, null, cause)
    }
  }
}
