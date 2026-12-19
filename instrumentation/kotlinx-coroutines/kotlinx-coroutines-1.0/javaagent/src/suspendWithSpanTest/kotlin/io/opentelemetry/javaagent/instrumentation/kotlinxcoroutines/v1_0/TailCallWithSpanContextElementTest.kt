/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kotlinxcoroutines.v1_0

import io.opentelemetry.context.Context
import io.opentelemetry.extension.kotlin.asContextElement
import io.opentelemetry.extension.kotlin.getOpenTelemetryContext
import io.opentelemetry.instrumentation.annotations.WithSpan
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension
import io.opentelemetry.sdk.testing.assertj.TraceAssert
import io.opentelemetry.sdk.trace.data.SpanData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.function.Consumer
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

// The span's context element is the only element the callee adds, under the OpenTelemetry key, so
// withContext with a saved OpenTelemetry element replaces all of it.
class TailCallWithSpanContextElementTest {

  companion object {
    @JvmStatic
    @RegisterExtension
    val testing = AgentInstrumentationExtension.create()

    private val pool = Executors.newSingleThreadExecutor()

    @JvmStatic
    @AfterAll
    fun shutdown() {
      pool.shutdown()
    }
  }

  private val tracer = testing.openTelemetry.getTracer("test")

  @Test
  fun `flow collected inside a saved element keeps working when an annotated helper reuses it`() {
    val saved = Context.current().asContextElement()

    val expected = runBlocking { withContext(saved) { flow { unannotatedEmitWith(this, saved) }.toList() } }
    assertThat(expected).containsExactly(1)
    assertThat(runBlocking { withContext(saved) { flow { annotatedEmitWith(this, saved) }.toList() } })
      .isEqualTo(expected)

    testing.waitAndAssertTraces(
      { trace -> trace.hasSpansSatisfyingExactly({ it.hasName("emit-with").hasNoParent() }) },
    )
  }

  @WithSpan("emit-with")
  private suspend fun annotatedEmitWith(collector: FlowCollector<Int>, element: CoroutineContext) = unannotatedEmitWith(collector, element)

  private suspend fun unannotatedEmitWith(collector: FlowCollector<Int>, element: CoroutineContext) = withContext(element) { collector.emit(1) }

  @Test
  fun `reattaching the span context from the continuation keeps the scopes balanced`() {
    runBlocking { annotatedReattach() }
    probe("main-after")
    pool.submit { probe("pool-after") }.get()

    // The probes started inside the annotated function inherit the span current there, and the
    // probes started afterwards, on this thread and on the pool thread, are roots.
    val traces = listOf(
      Consumer<TraceAssert> { trace ->
        trace.hasSpansSatisfyingExactly(
          { it.hasName("reattach").hasNoParent() },
          { it.hasName("before").hasParent(trace.getSpan(0)) },
          { it.hasName("same-thread").hasParent(trace.getSpan(0)) },
          { it.hasName("restored").hasParent(trace.getSpan(0)) },
          { it.hasName("pool").hasParent(trace.getSpan(0)) },
          { it.hasName("after-suspend").hasParent(trace.getSpan(0)) },
        )
      },
      Consumer<TraceAssert> { trace -> trace.hasSpansSatisfyingExactly({ it.hasName("main-after").hasNoParent() }) },
      Consumer<TraceAssert> { trace -> trace.hasSpansSatisfyingExactly({ it.hasName("pool-after").hasNoParent() }) },
    )
    testing.waitAndAssertSortedTraces(compareBy<List<SpanData>>({ it[0].name != "reattach" }, { it[0].name }), traces)
  }

  private fun probe(name: String) {
    tracer.spanBuilder(name).startSpan().end()
  }

  @WithSpan("reattach")
  private suspend fun annotatedReattach() = reattach()

  // Makes the context the runtime holds for the coroutine current again, as code that propagates it
  // would, on this thread and on another one.
  private suspend fun reattach() {
    val context = coroutineContext.getOpenTelemetryContext()
    probe("before")

    context.makeCurrent().use { probe("same-thread") }
    probe("restored")

    val done = CompletableFuture<Unit>()
    pool.execute(
      context.wrap(
        Runnable {
          probe("pool")
          done.complete(Unit)
        },
      ),
    )
    done.get(10, TimeUnit.SECONDS)

    withContext(Dispatchers.Default) { delay(5) }
    probe("after-suspend")
  }
}
