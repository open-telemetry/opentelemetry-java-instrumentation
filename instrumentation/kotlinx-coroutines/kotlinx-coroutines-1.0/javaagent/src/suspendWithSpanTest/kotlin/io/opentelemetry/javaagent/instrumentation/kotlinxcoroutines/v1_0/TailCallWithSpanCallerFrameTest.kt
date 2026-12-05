/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kotlinxcoroutines.v1_0

import io.opentelemetry.api.trace.Span
import io.opentelemetry.context.Context
import io.opentelemetry.extension.kotlin.asContextElement
import io.opentelemetry.instrumentation.annotations.WithSpan
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension
import io.opentelemetry.sdk.testing.assertj.TraceAssert
import io.opentelemetry.sdk.trace.data.SpanData
import io.opentelemetry.sdk.trace.data.StatusData
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ThreadContextElement
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.function.Consumer
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlin.coroutines.resume

// Behavior that depends on the coroutine caller frame chain, compared with and without the
// annotation.
class TailCallWithSpanCallerFrameTest {

  companion object {
    @JvmStatic
    @RegisterExtension
    val testing = AgentInstrumentationExtension.create()

    private val tag = ThreadLocal<String?>()
  }

  private val tracer = testing.openTelemetry.getTracer("test")

  // Starts a span that inherits the context current on the calling thread, to assert its parent.
  private fun probe(name: String) {
    tracer.spanBuilder(name).startSpan().end()
  }

  private val innerFirst = compareBy<List<SpanData>>({ it[0].name != "inner" }, { it[0].name })

  private fun innerTrace(child: String) = Consumer<TraceAssert> { trace ->
    trace.hasSpansSatisfyingExactly(
      { it.hasName("inner").hasNoParent() },
      { it.hasName(child).hasParent(trace.getSpan(0)) },
    )
  }

  private fun rootTrace(name: String) = Consumer<TraceAssert> { trace ->
    trace.hasSpansSatisfyingExactly({ it.hasName(name).hasNoParent() })
  }

  @Test
  fun `recovered stack trace includes the caller of a tail delegated WithSpan`() {
    val expected = recoveredMethods { unannotatedThrowing() }
    assertThat(expected).contains("throwingCaller")
    assertThat(recoveredMethods { annotatedThrowing() }).isEqualTo(expected)

    testing.waitAndAssertTraces(
      { trace ->
        trace.hasSpansSatisfyingExactly(
          { it.hasName("throwing").hasNoParent().hasStatus(StatusData.error()) },
        )
      },
    )
  }

  private fun recoveredMethods(call: suspend () -> Int): List<String> = runBlocking {
    try {
      throwingCaller(call)
      emptyList()
    } catch (e: IllegalStateException) {
      e.stackTrace.map { it.methodName }
    }
  }

  private suspend fun throwingCaller(call: suspend () -> Int): Int {
    val result = call()
    return result + 1
  }

  @WithSpan("throwing")
  private suspend fun annotatedThrowing(): Int = unannotatedThrowing()

  private suspend fun unannotatedThrowing(): Int = withContext(Dispatchers.IO) {
    delay(10)
    throw IllegalStateException("boom")
  }

  @Test
  fun `thread context element of an inner withContext does not leak to the outer code`() {
    val expected = tagAfterInnerWithContext { unannotatedDelay() }
    assertThat(expected).isNull()
    assertThat(tagAfterInnerWithContext { annotatedDelay() }).isEqualTo(expected)

    testing.waitAndAssertTraces(
      { trace ->
        trace.hasSpansSatisfyingExactly(
          { it.hasName("delay").hasNoParent() },
        )
      },
    )
  }

  private fun tagAfterInnerWithContext(call: suspend () -> Unit): String? = runBlocking {
    withContext(TagElement("inner")) {
      call()
    }
    tag.get()
  }

  @Test
  fun `thread context element of an inner withContext does not leak to the outer code after an unintercepted resume`() {
    val inner = tracer.spanBuilder("inner").startSpan()
    try {
      val expected = tagAfterUninterceptedResume(inner) { unannotatedUnintercepted(it) }
      assertThat(expected).isNull()
      assertThat(tagAfterUninterceptedResume(inner) { annotatedUnintercepted(it) }).isEqualTo(expected)
    } finally {
      inner.end()
    }

    testing.waitAndAssertTraces(
      { trace ->
        trace.hasSpansSatisfyingExactly(
          { it.hasName("inner").hasNoParent() },
          { it.hasName("unintercepted").hasParent(trace.getSpan(0)) },
        )
      },
    )
  }

  private fun tagAfterUninterceptedResume(inner: Span, call: suspend (Executor) -> Int): String? {
    val executor = Executors.newSingleThreadExecutor()
    try {
      return CompletableFuture.supplyAsync {
        runBlocking {
          withContext(Dispatchers.Unconfined) {
            withContext(TagElement("inner") + inner.storeInContext(Context.root()).asContextElement()) {
              call(executor)
            }
            tag.get()
          }
        }
      }.get(10, TimeUnit.SECONDS)
    } finally {
      executor.shutdown()
    }
  }

  @WithSpan("unintercepted")
  private suspend fun annotatedUnintercepted(executor: Executor) = unannotatedUnintercepted(executor)

  // resumed without interception, so no runtime frame applies the callee's context
  private suspend fun unannotatedUnintercepted(executor: Executor): Int {
    val value = suspendCoroutineUninterceptedOrReturn { continuation ->
      executor.execute { continuation.resume(1) }
      COROUTINE_SUSPENDED
    }
    return value + 1
  }

  @Test
  fun `otel context of an inner withContext does not leak to the outer code`() {
    val inner = tracer.spanBuilder("inner").startSpan()
    try {
      runBlocking {
        withContext(inner.storeInContext(Context.root()).asContextElement()) {
          annotatedDelay()
        }
        probe("after")
      }
    } finally {
      inner.end()
    }

    testing.waitAndAssertSortedTraces(innerFirst, listOf(innerTrace("delay"), rootTrace("after")))
  }

  @Test
  fun `inner withContext on an immediate dispatcher leaves its thread clean`() {
    val inner = tracer.spanBuilder("inner").startSpan()
    try {
      assertThat(tagAfterInnerWithContext(inner) { annotatedDelayFrame() }).isNull()
    } finally {
      inner.end()
    }

    testing.waitAndAssertSortedTraces(innerFirst, listOf(innerTrace("delay-frame"), rootTrace("thread")))
  }

  // The thread local the dispatcher thread is left with once the coroutine completes. A probe span
  // started on that thread records the context it is left with.
  private fun tagAfterInnerWithContext(inner: Span, call: suspend () -> Int): String? {
    ImmediateDispatcher().use { dispatcher ->
      runBlocking {
        withContext(dispatcher) {
          withContext(TagElement("inner") + inner.storeInContext(Context.root()).asContextElement()) {
            call()
          }
        }
      }
      return dispatcher.runOnThread {
        probe("thread")
        tag.get()
      }
    }
  }

  @Test
  fun `inner withContext leaves its thread clean when the callee ends in coroutineScope`() {
    val inner = tracer.spanBuilder("inner").startSpan()
    try {
      assertThat(tagsAfterInnerScope(inner) { annotatedCoroutineScope() }).containsExactly(null, null)
    } finally {
      inner.end()
    }

    testing.waitAndAssertSortedTraces(
      innerFirst,
      listOf(innerTrace("coroutine-scope"), rootTrace("after-run-blocking"), rootTrace("after-with-context")),
    )
  }

  @Test
  fun `inner withContext leaves its thread clean when the callee ends in supervisorScope`() {
    val inner = tracer.spanBuilder("inner").startSpan()
    try {
      assertThat(tagsAfterInnerScope(inner) { annotatedSupervisorScope() }).containsExactly(null, null)
    } finally {
      inner.end()
    }

    testing.waitAndAssertSortedTraces(
      innerFirst,
      listOf(innerTrace("supervisor-scope"), rootTrace("after-run-blocking"), rootTrace("after-with-context")),
    )
  }

  // The thread local of the code after the inner withContext, and of the thread once runBlocking
  // returns, each with a probe span started there. Runs on its own thread, so a leak does not reach
  // other tests.
  private fun tagsAfterInnerScope(inner: Span, call: suspend () -> Int): List<String?> {
    val executor = Executors.newSingleThreadExecutor()
    try {
      return CompletableFuture.supplyAsync({
        val afterWithContext = runBlocking(Context.root().asContextElement()) {
          withContext(TagElement("inner") + inner.storeInContext(Context.root()).asContextElement()) {
            call()
          }
          probe("after-with-context")
          tag.get()
        }
        probe("after-run-blocking")
        listOf(afterWithContext, tag.get())
      }, executor).get(10, TimeUnit.SECONDS)
    } finally {
      executor.shutdown()
    }
  }

  @WithSpan("coroutine-scope")
  private suspend fun annotatedCoroutineScope() = unannotatedCoroutineScope()

  // the scope's body completes last, so the scope resumes the caller from within the body
  private suspend fun unannotatedCoroutineScope(): Int = coroutineScope {
    delay(10)
    1
  }

  @WithSpan("supervisor-scope")
  private suspend fun annotatedSupervisorScope() = unannotatedSupervisorScope()

  private suspend fun unannotatedSupervisorScope(): Int = supervisorScope {
    delay(10)
    1
  }

  // A caller that finishes the inner withContext on another thread before the callee's thread
  // unwinds leaves both threads clean.
  @Test
  fun `inner withContext leaves both threads clean when the caller resumes on another thread`() {
    val inner = tracer.spanBuilder("inner").startSpan()
    try {
      assertThat(tagsWithCallerOnOtherThread(inner) { annotatedDelayFrame() }).containsExactly(null, null)
    } finally {
      inner.end()
    }

    testing.waitAndAssertSortedTraces(
      innerFirst,
      listOf(innerTrace("delay-frame"), rootTrace("thread"), rootTrace("thread")),
    )
  }

  private fun tagsWithCallerOnOtherThread(inner: Span, call: suspend () -> Int): List<String?> {
    TwoThreadDispatcher().use { dispatcher ->
      runBlocking {
        withContext(dispatcher) {
          withContext(TagElement("inner") + inner.storeInContext(Context.root()).asContextElement()) {
            call()
          }
        }
      }
      return dispatcher.threadStates {
        probe("thread")
        tag.get()
      }
    }
  }

  // Dispatches to the other of two threads. A dispatch from the first thread waits until the
  // second one has run the task, so a caller dispatched from the first thread completes before
  // the first thread unwinds the task that dispatched it.
  private class TwoThreadDispatcher :
    CoroutineDispatcher(),
    AutoCloseable {
    @Volatile private var firstThread: Thread? = null
    private val first = Executors.newSingleThreadExecutor { runnable -> Thread(runnable).also { firstThread = it } }
    private val second = Executors.newSingleThreadExecutor()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
      if (Thread.currentThread() === firstThread) {
        second.submit(block).get(10, TimeUnit.SECONDS)
      } else {
        first.execute(block)
      }
    }

    fun <T> threadStates(block: () -> T): List<T> = listOf(first, second).map { it.submit(Callable(block)).get(10, TimeUnit.SECONDS) }

    override fun close() {
      first.shutdown()
      second.shutdown()
    }
  }

  @Test
  fun `caller on a dispatcher that can not dispatch resumes after tail delegated WithSpan`() {
    assertThat(resultOnUnconfinedWrapper { unannotatedDelayFrame() }).isEqualTo(1)
    assertThat(resultOnUnconfinedWrapper { annotatedDelayFrame() }).isEqualTo(1)

    testing.waitAndAssertTraces(
      { trace ->
        trace.hasSpansSatisfyingExactly(
          { it.hasName("delay-frame").hasNoParent() },
        )
      },
    )
  }

  private fun resultOnUnconfinedWrapper(call: suspend () -> Int): Int = CompletableFuture.supplyAsync {
    runBlocking {
      withContext(UnconfinedWrapper) {
        withContext(TagElement("inner")) {
          call()
        }
      }
    }
  }.get(10, TimeUnit.SECONDS)

  // Like UnconfinedTestDispatcher, never needs a dispatch and rejects one.
  private object UnconfinedWrapper : CoroutineDispatcher() {
    override fun isDispatchNeeded(context: CoroutineContext): Boolean = false

    override fun dispatch(context: CoroutineContext, block: Runnable) = Dispatchers.Unconfined.dispatch(context, block)
  }

  @WithSpan("delay-frame")
  private suspend fun annotatedDelayFrame() = unannotatedDelayFrame()

  // not a tail call, so the callee has a frame of its own that the dispatcher resumes
  private suspend fun unannotatedDelayFrame(): Int {
    delay(10)
    return 1
  }

  // Like Dispatchers.Main.immediate, runs the coroutine inline when already on its thread.
  private class ImmediateDispatcher :
    CoroutineDispatcher(),
    AutoCloseable {
    @Volatile private var thread: Thread? = null
    private val executor = Executors.newSingleThreadExecutor { runnable -> Thread(runnable).also { thread = it } }

    override fun isDispatchNeeded(context: CoroutineContext): Boolean = Thread.currentThread() !== thread

    override fun dispatch(context: CoroutineContext, block: Runnable) = executor.execute(block)

    fun <T> runOnThread(block: () -> T): T = executor.submit(Callable(block)).get(10, TimeUnit.SECONDS)

    override fun close() = executor.shutdown()
  }

  @WithSpan("delay")
  private suspend fun annotatedDelay() = unannotatedDelay()

  private suspend fun unannotatedDelay() = delay(10)

  private class TagElement(private val value: String) : ThreadContextElement<String?> {
    companion object Key : CoroutineContext.Key<TagElement>

    override val key: CoroutineContext.Key<TagElement> get() = Key

    override fun updateThreadContext(context: CoroutineContext): String? {
      val previous = tag.get()
      tag.set(value)
      return previous
    }

    override fun restoreThreadContext(context: CoroutineContext, oldState: String?) {
      tag.set(oldState)
    }
  }
}
