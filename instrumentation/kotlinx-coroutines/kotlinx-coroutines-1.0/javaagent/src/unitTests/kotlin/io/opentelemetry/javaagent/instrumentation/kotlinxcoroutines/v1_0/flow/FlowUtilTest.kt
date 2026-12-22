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
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.mockito.Mock
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.junit.jupiter.MockitoExtension
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicInteger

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
  fun `ends once for concurrent collections`() = runBlocking {
    withTimeout(10_000) {
      val collectors = AtomicInteger()
      val ready = CompletableDeferred<Unit>()
      val source = flow {
        if (collectors.incrementAndGet() == 2) {
          ready.complete(Unit)
        }
        ready.await()
        emit(1)
      }
      val wrapped = onComplete(source, instrumenter, context, "request")

      val results = List(2) {
        async(Dispatchers.Default) { wrapped.toList() }
      }
      results.forEach { assertThat(it.await()).containsExactly(1) }

      verify(instrumenter).end(context, "request", null, null)
      verifyNoMoreInteractions(instrumenter)
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = [false, true])
  fun `ends once for repeated unsuccessful collections`(cancelled: Boolean) {
    val exception = if (cancelled) CancellationException("collection cancelled") else IllegalStateException("collection failed")
    val source = flow<Int> { throw exception }
    val wrapped = onComplete(source, instrumenter, context, "request")

    repeat(2) {
      assertThatThrownBy { runBlocking { wrapped.toList() } }.isSameAs(exception)
    }

    verify(instrumenter).end(context, "request", null, exception)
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
