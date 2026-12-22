/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kotlinxcoroutines.v1_0.flow

import io.opentelemetry.context.Context
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.junit.jupiter.MockitoExtension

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
}
