/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kotlinxcoroutines.v1_0

import io.opentelemetry.api.trace.Tracer
import io.opentelemetry.context.Context
import io.opentelemetry.extension.kotlin.asContextElement
import io.opentelemetry.instrumentation.annotations.WithSpan
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension
import io.opentelemetry.sdk.testing.assertj.TraceAssert
import io.opentelemetry.sdk.trace.data.SpanData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ThreadContextElement
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.function.Consumer
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// Serial requests on one callback queue, each running nested annotated functions that change an
// application thread local with withContext on the same dispatcher (#21226). The queue must be
// outside every request's scopes whenever a callback returns.
class TailCallWithSpanRequestsLeakTest {

  companion object {
    @JvmStatic
    @RegisterExtension
    val testing = AgentInstrumentationExtension.create()

    private val marker = ThreadLocal<String?>()
  }

  private val tracer = testing.openTelemetry.getTracer("test")

  @Test
  fun `nested annotated functions on a reused queued dispatcher leave the queue thread clean`() {
    val executor = ObservedExecutor(tracer)
    executor.asCoroutineDispatcher().use { dispatcher ->
      repeat(3) { request(executor, dispatcher, it) }
    }
    assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue()

    // The executor observed the thread after every callback, including the resumptions that the
    // requests queued.
    assertThat(executor.markers).hasSizeGreaterThan(3)
    assertThat(executor.markers).containsOnlyNulls()

    // A probe span started after each callback inherits whatever context the thread was left with,
    // so each probe must be the root of its own trace.
    val traces = listOf(requestTrace(0), requestTrace(1), requestTrace(2)) + List(executor.markers.size) { probeTrace() }
    testing.waitAndAssertSortedTraces(requestsFirst, traces)
  }

  private val requestsFirst = compareBy<List<SpanData>>({ !it[0].name.startsWith("request") }, { it[0].name })

  private fun probeTrace() = Consumer<TraceAssert> { trace ->
    trace.hasSpansSatisfyingExactly({ it.hasName("probe").hasNoParent() })
  }

  private fun requestTrace(index: Int) = Consumer<TraceAssert> { trace ->
    trace.hasSpansSatisfyingExactly(
      { it.hasName("request-$index").hasNoParent() },
      { it.hasName("outer").hasParent(trace.getSpan(0)) },
      { it.hasName("inner").hasParent(trace.getSpan(1)) },
    )
  }

  private fun request(executor: ObservedExecutor, dispatcher: CoroutineContext, index: Int) {
    val done = CountDownLatch(1)
    val failure = AtomicReference<Throwable?>()
    val future = CompletableFuture<Int>()
    executor.execute {
      val span = tracer.spanBuilder("request-$index").startSpan()
      val scope = span.makeCurrent()
      try {
        CoroutineScope(dispatcher).launch(Context.current().asContextElement()) {
          try {
            outer(future)
          } catch (t: Throwable) {
            failure.set(t)
          } finally {
            span.end()
            done.countDown()
          }
        }
        // Queued behind the coroutine's first run, so awaiting the future suspends the coroutine.
        executor.execute { future.complete(index) }
      } finally {
        scope.close()
      }
    }
    assertThat(done.await(10, TimeUnit.SECONDS)).isTrue()
    assertThat(failure.get()).isNull()
  }

  @WithSpan("outer")
  private suspend fun outer(future: CompletableFuture<Int>): Int = withContext(MarkerElement("outer")) { inner(future) }

  @WithSpan("inner")
  private suspend fun inner(future: CompletableFuture<Int>): Int = withContext(MarkerElement("inner")) { await(future) }

  private suspend fun await(future: CompletableFuture<Int>): Int = suspendCancellableCoroutine { continuation ->
    future.whenComplete { value, error ->
      if (error != null) {
        continuation.resumeWithException(error)
      } else {
        continuation.resume(value)
      }
    }
  }

  // A single thread that, after each task returns, starts a probe span and records the application
  // thread local.
  private class ObservedExecutor(private val tracer: Tracer) :
    ThreadPoolExecutor(
      1,
      1,
      0,
      TimeUnit.SECONDS,
      LinkedBlockingQueue(),
      { task -> Thread(task, "callback-loop").also { it.isDaemon = true } },
    ) {
    val markers = CopyOnWriteArrayList<String?>()

    override fun afterExecute(task: Runnable, error: Throwable?) {
      tracer.spanBuilder("probe").startSpan().end()
      markers += marker.get()
    }
  }

  private class MarkerElement(private val value: String) : ThreadContextElement<String?> {
    companion object Key : CoroutineContext.Key<MarkerElement>

    override val key: CoroutineContext.Key<MarkerElement> get() = Key

    override fun updateThreadContext(context: CoroutineContext): String? {
      val previous = marker.get()
      marker.set(value)
      return previous
    }

    override fun restoreThreadContext(context: CoroutineContext, oldState: String?) {
      marker.set(oldState)
    }
  }
}
