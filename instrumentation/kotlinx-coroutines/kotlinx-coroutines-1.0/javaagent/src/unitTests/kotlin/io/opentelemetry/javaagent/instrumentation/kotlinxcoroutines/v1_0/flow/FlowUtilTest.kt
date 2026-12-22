/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kotlinxcoroutines.v1_0.flow

import io.opentelemetry.context.Context
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.junit.jupiter.MockitoExtension
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@ExtendWith(MockitoExtension::class)
@ExperimentalCoroutinesApi
class FlowUtilTest {
  @Mock
  private lateinit var instrumenter: Instrumenter<String, String>

  private val context = Context.root()

  @Test
  fun `ends once for repeated collections`() = runBlocking {
    val wrapped = onComplete(flowOf(1, 2, 3), instrumenter, context, "request")

    verifyNoInteractions(instrumenter)
    repeat(2) {
      assertThat(wrapped.toList()).containsExactly(1, 2, 3)
    }

    verify(instrumenter).end(context, "request", null, null)
    verifyNoMoreInteractions(instrumenter)
  }

  @Test
  fun `ends once when failing collections complete concurrently`() = runBlocking {
    val failure = IllegalStateException("collection failed")
    val endStarted = CompletableDeferred<Unit>()
    val releaseEnd = CountDownLatch(1)
    doAnswer {
      if (endStarted.complete(Unit)) {
        assertThat(releaseEnd.await(10, TimeUnit.SECONDS)).isTrue()
      }
      null
    }.`when`(instrumenter).end(context, "request", null, failure)
    val wrapped = onComplete(flow<Int> { throw failure }, instrumenter, context, "request")

    val first = async(Dispatchers.Default) { runCatching { wrapped.toList() }.exceptionOrNull() }
    try {
      withTimeout(10_000) { endStarted.await() }
      assertThat(runCatching { wrapped.toList() }.exceptionOrNull()).isSameAs(failure)
    } finally {
      releaseEnd.countDown()
    }
    assertThat(first.await()).isSameAs(failure)

    verify(instrumenter).end(context, "request", null, failure)
    verifyNoMoreInteractions(instrumenter)
  }

  @Test
  fun `does not retry completion when end throws`() {
    val exception = IllegalStateException("end failed")
    doThrow(exception).`when`(instrumenter).end(context, "request", null, null)
    val wrapped = onComplete(flowOf(1), instrumenter, context, "request")

    assertThatThrownBy { runBlocking { wrapped.toList() } }.isSameAs(exception)
    runBlocking {
      assertThat(wrapped.toList()).containsExactly(1)
    }

    verify(instrumenter).end(context, "request", null, null)
    verifyNoMoreInteractions(instrumenter)
  }
}
