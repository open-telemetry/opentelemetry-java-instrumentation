/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kotlinxcoroutines.v1_0.flow

import io.opentelemetry.instrumentation.annotations.WithSpan
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension
import io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo
import io.opentelemetry.semconv.CodeAttributes.CODE_FUNCTION_NAME
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.count
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.extension.RegisterExtension
import java.time.Clock
import java.util.concurrent.TimeUnit
import java.util.function.Consumer

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@ExperimentalCoroutinesApi
class FlowWithSpanTest {

  companion object {
    @JvmField
    @RegisterExtension
    val testing = AgentInstrumentationExtension.builder()
      .allowAdditionalSpanScopes("io.opentelemetry.opentelemetry-instrumentation-annotations-1.16")
      .build()
  }

  @Test
  fun `test method returning Flow with WithSpan annotation`() {
    var flowStartTime: Long = 0
    runBlocking {
      val flow = simple()
      val now = Clock.systemUTC().instant()
      flowStartTime = TimeUnit.SECONDS.toNanos(now.epochSecond) + now.nano
      repeat(2) {
        assertThat(flow.count()).isEqualTo(3)
      }
    }

    testing.waitAndAssertTraces(
      { trace ->
        trace.hasSpansSatisfyingExactly(
          {
            it.hasName("FlowWithSpanTest.simple")
              .hasNoParent()
              .hasAttributesSatisfyingExactly(
                equalTo(CODE_FUNCTION_NAME, this.javaClass.name + ".simple")
              )
              .satisfies(Consumer { spanData ->
                assertThat(spanData.endEpochNanos).isGreaterThan(flowStartTime)
              })
          }
        )
      }
    )
  }

  @WithSpan
  fun simple(): Flow<Int> = flow {
    for (i in 1..3) {
      delay(100)
      emit(i)
    }
  }
}
