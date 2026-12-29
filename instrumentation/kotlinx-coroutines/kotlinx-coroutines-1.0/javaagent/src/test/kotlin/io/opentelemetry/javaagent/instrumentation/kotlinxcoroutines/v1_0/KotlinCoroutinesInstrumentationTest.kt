/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kotlinxcoroutines.v1_0

import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.context.Context
import io.opentelemetry.context.ContextKey
import io.opentelemetry.context.Scope
import io.opentelemetry.extension.kotlin.asContextElement
import io.opentelemetry.extension.kotlin.getOpenTelemetryContext
import io.opentelemetry.instrumentation.annotations.SpanAttribute
import io.opentelemetry.instrumentation.annotations.WithSpan
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension
import io.opentelemetry.instrumentation.testing.util.TelemetryDataUtil.orderByRootSpanName
import io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo
import io.opentelemetry.sdk.testing.assertj.TraceAssert
import io.opentelemetry.sdk.trace.data.StatusData
import io.opentelemetry.semconv.CodeAttributes.CODE_FUNCTION_NAME
import io.vertx.core.Vertx
import io.vertx.kotlin.coroutines.dispatcher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.ThreadContextElement
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactive.awaitSingle
import kotlinx.coroutines.reactor.mono
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assumptions
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.Arguments.arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.function.Consumer
import java.util.stream.Stream
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlin.coroutines.jvm.internal.CoroutineStackFrame

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@ExperimentalCoroutinesApi
class KotlinCoroutinesInstrumentationTest {

  companion object {
    val threadPool = Executors.newFixedThreadPool(2)
    val singleThread = Executors.newSingleThreadExecutor()
    val vertx = Vertx.vertx()

    @JvmStatic
    @RegisterExtension
    val testing = AgentInstrumentationExtension.builder()
      .allowAdditionalSpanScopes("io.opentelemetry.opentelemetry-instrumentation-annotations-1.16")
      .build()
  }

  @AfterAll
  fun shutdown() {
    threadPool.shutdown()
    singleThread.shutdown()
    vertx.close()
  }

  val tracer = testing.openTelemetry.getTracer("test")

  @ParameterizedTest
  @MethodSource("dispatchersSourceArguments")
  fun `cancellation prevents trace`(dispatcher: DispatcherWrapper) {
    runCatching {
      runTest(dispatcher) {
        tracedChild("preLaunch")

        launch(start = CoroutineStart.UNDISPATCHED) {
          throw Exception("Child Error")
        }

        yield()

        tracedChild("postLaunch")
      }
    }

    testing.waitAndAssertTraces(
      { trace ->
        trace.hasSpansSatisfyingExactly(
          {
            it.hasName("parent")
              .hasNoParent()
          },
          {
            it.hasName("preLaunch")
              .hasParent(trace.getSpan(0))
          },
        )
      },
    )
  }

  @ParameterizedTest
  @MethodSource("dispatchersSourceArguments")
  fun `propagates across nested jobs`(dispatcher: DispatcherWrapper) {
    runTest(dispatcher) {
      val goodDeferred = async { 1 }

      launch {
        goodDeferred.await()
        launch { tracedChild("nested") }
      }
    }

    testing.waitAndAssertTraces(
      { trace ->
        trace.hasSpansSatisfyingExactly(
          {
            it.hasName("parent")
              .hasNoParent()
          },
          {
            it.hasName("nested")
              .hasParent(trace.getSpan(0))
          },
        )
      },
    )
  }

  @Test
  fun `deferred completion`() {
    runTest(Dispatchers.Default) {
      val keptPromise = CompletableDeferred<Boolean>()
      val brokenPromise = CompletableDeferred<Boolean>()
      val afterPromise = async {
        keptPromise.await()
        tracedChild("keptPromise")
      }
      val afterPromise2 = async {
        listOf(afterPromise, keptPromise).awaitAll()
        tracedChild("keptPromise2")
      }
      val failedAfterPromise = async {
        brokenPromise
          .runCatching { await() }
          .onFailure { tracedChild("brokenPromise") }
      }

      launch {
        tracedChild("future1")
        keptPromise.complete(true)
        brokenPromise.completeExceptionally(IllegalStateException())
      }

      listOf(afterPromise, afterPromise2, failedAfterPromise).awaitAll()
    }

    testing.waitAndAssertTraces(
      { trace ->
        trace.hasSpansSatisfyingExactlyInAnyOrder(
          {
            it.hasName("parent")
              .hasNoParent()
          },
          {
            it.hasName("future1")
              .hasParent(trace.getSpan(0))
          },
          {
            it.hasName("keptPromise")
              .hasParent(trace.getSpan(0))
          },
          {
            it.hasName("keptPromise2")
              .hasParent(trace.getSpan(0))
          },
          {
            it.hasName("brokenPromise")
              .hasParent(trace.getSpan(0))
          },
        )
      },
    )
  }

  @Test
  fun `first completed deferred`() {
    runTest(Dispatchers.Default) {
      val children = listOf(
        async {
          tracedChild("timeout1")
          false
        },
        async {
          tracedChild("timeout2")
          false
        },
        async {
          tracedChild("timeout3")
          true
        },
      )

      withTimeout(TimeUnit.SECONDS.toMillis(30)) {
        select<Boolean> {
          children.forEach { child ->
            child.onAwait { it }
          }
        }
      }
    }

    testing.waitAndAssertTraces(
      { trace ->
        trace.hasSpansSatisfyingExactlyInAnyOrder(
          {
            it
              .hasName("parent")
              .hasNoParent()
          },
          {
            it
              .hasName("timeout1")
              .hasParent(trace.getSpan(0))
          },
          {
            it
              .hasName("timeout2")
              .hasParent(trace.getSpan(0))
          },
          {
            it
              .hasName("timeout3")
              .hasParent(trace.getSpan(0))
          },
        )
      },
    )
  }

  @Test
  fun `concurrent suspend functions`() {
    val numIters = 100
    runBlocking {
      for (i in 0 until numIters) {
        GlobalScope.launch {
          a(i.toLong())
        }
        GlobalScope.launch {
          b(i.toLong())
        }
      }
    }

    // This generates numIters each of "a calls a2" and "b calls b2" traces.  Each
    // trace should have a single pair of spans (a and a2) and each of those spans
    // should have the same iteration number (attribute "iter").
    // The traces are in some random order, so let's keep track and make sure we see
    // each iteration # exactly once
    val assertions = mutableListOf<Consumer<TraceAssert>>()
    for (i in 0 until numIters) {
      assertions.add { trace ->
        trace.hasSpansSatisfyingExactly(
          {
            it.hasName("a")
              .hasNoParent()
          },
          {
            it.hasName("a2")
              .hasParent(trace.getSpan(0))
          },
        )
      }
    }
    for (i in 0 until numIters) {
      assertions.add { trace ->
        trace.hasSpansSatisfyingExactly(
          {
            it.hasName("b")
              .hasNoParent()
          },
          {
            it.hasName("b2")
              .hasParent(trace.getSpan(0))
          },
        )
      }
    }

    testing.waitAndAssertSortedTraces(
      orderByRootSpanName("a", "b"),
      *assertions.toTypedArray(),
    )
  }

  @ParameterizedTest
  @MethodSource("dispatchersSourceArguments")
  fun `traced mono`(dispatcherWrapper: DispatcherWrapper) {
    runTest(dispatcherWrapper) {
      mono(dispatcherWrapper.dispatcher) {
        tracedChild("child")
      }.awaitSingle()
    }

    testing.waitAndAssertTraces(
      { trace ->
        trace.hasSpansSatisfyingExactly(
          {
            it.hasName("parent")
              .hasNoParent()
          },
          {
            it.hasName("child")
              .hasParent(trace.getSpan(0))
          },
        )
      },
    )
  }

  private val animalKey: ContextKey<String> = ContextKey.named("animal")

  @ParameterizedTest
  @MethodSource("dispatchersSourceArguments")
  fun `context contains expected value`(dispatcher: DispatcherWrapper) {
    runTest(dispatcher) {
      val context1 = Context.current().with(animalKey, "cat")
      runBlocking(context1.asContextElement()) {
        assertThat(Context.current().get(animalKey)).isEqualTo("cat")
        assertThat(coroutineContext.getOpenTelemetryContext().get(animalKey)).isEqualTo("cat")
        tracedChild("nested1")
        withContext(context1.with(animalKey, "dog").asContextElement()) {
          assertThat(Context.current().get(animalKey)).isEqualTo("dog")
          assertThat(coroutineContext.getOpenTelemetryContext().get(animalKey)).isEqualTo("dog")
          tracedChild("nested2")
        }
      }
    }

    testing.waitAndAssertTraces(
      { trace ->
        trace.hasSpansSatisfyingExactly(
          {
            it.hasName("parent")
              .hasNoParent()
          },
          {
            it.hasName("nested1")
              .hasParent(trace.getSpan(0))
          },
          {
            it.hasName("nested2")
              .hasParent(trace.getSpan(0))
          },
        )
      },
    )
  }

  @Test
  fun `test WithSpan annotation`() {
    runBlocking {
      annotated1()
    }

    testing.waitAndAssertTraces(
      { trace ->
        trace.hasSpansSatisfyingExactly(
          {
            it.hasName("a1")
              .hasNoParent()
              .hasAttributesSatisfyingExactly(
                equalTo(CODE_FUNCTION_NAME, this.javaClass.name + ".annotated1")
              )
          },
          {
            it.hasName("KotlinCoroutinesInstrumentationTest.annotated2")
              .hasParent(trace.getSpan(0))
              .hasAttributesSatisfyingExactly(
                equalTo(CODE_FUNCTION_NAME, this.javaClass.name + ".annotated2"),
                equalTo(AttributeKey.longKey("byteValue"), 1),
                equalTo(AttributeKey.longKey("intValue"), 4),
                equalTo(AttributeKey.longKey("longValue"), 5),
                equalTo(AttributeKey.longKey("shortValue"), 6),
                equalTo(AttributeKey.doubleKey("doubleValue"), 2.0),
                equalTo(AttributeKey.doubleKey("floatValue"), 3.0),
                equalTo(AttributeKey.booleanKey("booleanValue"), true),
                equalTo(AttributeKey.stringKey("charValue"), "a"),
                equalTo(AttributeKey.stringKey("nullableCharValue"), "z"),
                equalTo(AttributeKey.stringKey("stringValue"), "test")
              )
          }
        )
      }
    )
  }

  @WithSpan(value = "a1", kind = SpanKind.CLIENT)
  private suspend fun annotated1() {
    delay(10)
    annotated2(1, true, 'a', 'z', 2.0, 3.0f, 4, 5, 6, "test")
  }

  @WithSpan
  private suspend fun annotated2(
    @SpanAttribute byteValue: Byte,
    @SpanAttribute booleanValue: Boolean,
    @SpanAttribute charValue: Char,
    @SpanAttribute nullableCharValue: Char?,
    @SpanAttribute doubleValue: Double,
    @SpanAttribute floatValue: Float,
    @SpanAttribute intValue: Int,
    @SpanAttribute longValue: Long,
    @SpanAttribute shortValue: Short,
    @SpanAttribute("stringValue") s: String
  ) {
    delay(10)
  }

  @Test
  fun `test WithSpan annotation on top-level function`() {
    runBlocking {
      topLevelAnnotated(1, 2, "test", "unannotated")
    }

    testing.waitAndAssertTraces(
      { trace ->
        trace.hasSpansSatisfyingExactly(
          {
            it.hasName("TopLevelFunctionsKt.topLevelAnnotated")
              .hasNoParent()
              .hasAttributesSatisfyingExactly(
                equalTo(CODE_FUNCTION_NAME, "io.opentelemetry.javaagent.instrumentation.kotlinxcoroutines.v1_0.TopLevelFunctionsKt.topLevelAnnotated"),
                equalTo(AttributeKey.longKey("intValue"), 1),
                equalTo(AttributeKey.longKey("longValue"), 2),
                equalTo(AttributeKey.stringKey("stringValue"), "test")
              )
          }
        )
      }
    )
  }

  // regression test for https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/12837
  @Test
  fun `WithSpan restores effective context after unannotated suspension`() {
    val rootSpan = tracer.spanBuilder("root").startSpan()
    runBlocking(Context.root().asContextElement()) {
      withContext(TestContextElement(rootSpan.storeInContext(Context.root()))) {
        annotatedIntermediate()
        tracer.spanBuilder("after").startSpan().end()
      }
    }
    rootSpan.end()

    testing.waitAndAssertTraces(
      { trace ->
        trace.hasSpansSatisfyingExactly(
          {
            it.hasName("root")
              .hasNoParent()
          },
          {
            it.hasName("intermediate")
              .hasParent(trace.getSpan(0))
          },
          {
            it.hasName("leaf")
              .hasParent(trace.getSpan(1))
          },
          {
            it.hasName("leaf")
              .hasParent(trace.getSpan(1))
          },
          {
            it.hasName("after")
              .hasParent(trace.getSpan(0))
          },
        )
      },
    )
  }

  @WithSpan("intermediate")
  private suspend fun annotatedIntermediate() {
    unannotatedIntermediate()
  }

  private suspend fun unannotatedIntermediate() {
    annotatedLeaf()
    annotatedLeaf()
  }

  @WithSpan("leaf")
  private suspend fun annotatedLeaf() {
    delay(10)
  }

  @Test
  fun `WithSpan preserves coroutine stack frames`() {
    runBlocking {
      stackFrameCaller()
    }
  }

  private suspend fun stackFrameCaller() {
    annotatedStackFrame()
    yield()
  }

  @WithSpan("stack-frame")
  private suspend fun annotatedStackFrame() {
    inspectStackFrame()
  }

  private suspend fun inspectStackFrame() {
    suspendCoroutineUninterceptedOrReturn<Unit> { continuation ->
      assertThat(continuation).isInstanceOf(CoroutineStackFrame::class.java)
      val frame = continuation as CoroutineStackFrame
      assertThat(frame.callerFrame).isNotNull()
      assertThat(frame.getStackTraceElement()).isNull()
      Unit
    }
  }

  @Test
  fun `WithSpan ends span on failed completion`() {
    val exception = IllegalStateException("expected")
    val result = runCatching {
      runBlocking {
        annotatedFailure(exception)
      }
    }

    assertThat(result.exceptionOrNull()).isSameAs(exception)
    testing.waitAndAssertTraces(
      { trace ->
        trace.hasSpansSatisfyingExactly(
          {
            it.hasName("failing")
              .hasNoParent()
              .hasStatus(StatusData.error())
              .hasException(exception)
          },
        )
      },
    )
  }

  @WithSpan("failing")
  private suspend fun annotatedFailure(exception: RuntimeException) {
    unannotatedFailure(exception)
  }

  private suspend fun unannotatedFailure(exception: RuntimeException) {
    delay(10)
    throw exception
  }

  @ParameterizedTest
  @ValueSource(booleans = [false, true])
  @Disabled("Tail-call @WithSpan continuations can resume application code on the wrong thread, breaking dispatcher confinement and thread-bound state such as Spring transactions: https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/20744")
  fun `tail delay preserves dispatcher`(annotated: Boolean) {
    val threads = runBlocking {
      withContext(singleThread.asCoroutineDispatcher()) {
        val callerThread = Thread.currentThread()
        if (annotated) {
          annotatedDelay()
        } else {
          delay(100)
        }
        callerThread to Thread.currentThread()
      }
    }

    if (annotated) {
      testing.waitAndAssertTraces(
        { trace ->
          trace.hasSpansSatisfyingExactly(
            { it.hasName("tail-delay") },
          )
        },
      )
    }
    assertThat(threads.second).isSameAs(threads.first)
  }

  @WithSpan("tail-delay")
  private suspend fun annotatedDelay() = delay(100)

  @ParameterizedTest
  @ValueSource(booleans = [false, true])
  @Disabled("Tail-call @WithSpan continuations can resume application code on the wrong thread, breaking dispatcher confinement and thread-bound state such as Spring transactions: https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/20744")
  fun `tail withContext preserves dispatcher`(annotated: Boolean) {
    val threads = runBlocking {
      withContext(singleThread.asCoroutineDispatcher()) {
        val callerThread = Thread.currentThread()
        if (annotated) {
          annotatedWithContext(threadPool.asCoroutineDispatcher())
        } else {
          withContext(threadPool.asCoroutineDispatcher()) {
            delay(100)
          }
        }
        callerThread to Thread.currentThread()
      }
    }

    if (annotated) {
      testing.waitAndAssertTraces(
        { trace ->
          trace.hasSpansSatisfyingExactly(
            { it.hasName("tail-with-context") },
          )
        },
      )
    }
    assertThat(threads.second).isSameAs(threads.first)
  }

  @WithSpan("tail-with-context")
  private suspend fun annotatedWithContext(dispatcher: CoroutineDispatcher) = withContext(dispatcher) {
    delay(100)
  }

  // regression test for https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/9312
  @Test
  fun `test class with default constructor argument`() {
    runBlocking {
      val classDefaultConstructorArguments = ClazzWithDefaultConstructorArguments()
      classDefaultConstructorArguments.sayHello()
    }

    testing.waitAndAssertTraces(
      { trace ->
        trace.hasSpansSatisfyingExactly(
          {
            it.hasName("ClazzWithDefaultConstructorArguments.sayHello")
              .hasNoParent()
              .hasAttributesSatisfyingExactly(
                equalTo(CODE_FUNCTION_NAME, ClazzWithDefaultConstructorArguments::class.qualifiedName + ".sayHello")
              )
          }
        )
      }
    )
  }

  private fun tracedChild(opName: String) {
    tracer.spanBuilder(opName).startSpan().end()
  }

  private fun <T> runTest(dispatcherWrapper: DispatcherWrapper, block: suspend CoroutineScope.() -> T): T = runTest(dispatcherWrapper.dispatcher, block)

  private fun <T> runTest(dispatcher: CoroutineDispatcher, block: suspend CoroutineScope.() -> T): T {
    val parentSpan = tracer.spanBuilder("parent").startSpan()
    val parentScope = parentSpan.makeCurrent()
    try {
      return runBlocking(dispatcher, block = block)
    } finally {
      parentSpan.end()
      parentScope.close()
    }
  }

  private suspend fun a(iter: Long) {
    var span = tracer.spanBuilder("a").startSpan()
    span.setAttribute("iter", iter)
    withContext(span.asContextElement()) {
      delay(10)
      a2(iter)
    }
    span.end()
  }

  private suspend fun a2(iter: Long) {
    var span = tracer.spanBuilder("a2").startSpan()
    span.setAttribute("iter", iter)
    withContext(span.asContextElement()) {
      delay(10)
    }
    span.end()
  }

  private suspend fun b(iter: Long) {
    var span = tracer.spanBuilder("b").startSpan()
    span.setAttribute("iter", iter)
    withContext(span.asContextElement()) {
      delay(10)
      b2(iter)
    }
    span.end()
  }

  private suspend fun b2(iter: Long) {
    var span = tracer.spanBuilder("b2").startSpan()
    span.setAttribute("iter", iter)
    withContext(span.asContextElement()) {
      delay(10)
    }
    span.end()
  }

  private fun dispatchersSourceArguments(): Stream<Arguments> = Stream.of(
    // Wrap dispatchers since it seems that ParameterizedTest tries to automatically close
    // Closeable arguments with no way to avoid it.
    arguments(DispatcherWrapper(Dispatchers.Default)),
    arguments(DispatcherWrapper(Dispatchers.IO)),
    arguments(DispatcherWrapper(Dispatchers.Unconfined)),
    arguments(DispatcherWrapper(threadPool.asCoroutineDispatcher())),
    arguments(DispatcherWrapper(singleThread.asCoroutineDispatcher())),
    arguments(DispatcherWrapper(vertx.dispatcher()))
  )

  class DispatcherWrapper(val dispatcher: CoroutineDispatcher) {
    override fun toString(): String = dispatcher.toString()
  }

  // regression test for https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/7837
  // tests that a custom ThreadContextElement runs after KotlinContextElement that is used for
  // context propagation in coroutines
  @Test
  fun `test custom context element`() {
    val testValue = "test-value"
    val contextKey = ContextKey.named<String>("test-key")
    val scope = Context.current().with(contextKey, "wrong value").makeCurrent()
    scope.use {
      runBlocking {
        val context = Context.current().with(contextKey, testValue)
        withContext(TestContextElement(context)) {
          delay(10)
          val result = Context.current().get(contextKey)
          assertThat(result).isEqualTo(testValue)
        }
      }
    }
  }

  class TestContextElement(private val otelContext: Context) : ThreadContextElement<Scope> {
    companion object Key : CoroutineContext.Key<TestContextElement> {
    }

    override val key: CoroutineContext.Key<TestContextElement>
      get() = Key

    override fun restoreThreadContext(context: CoroutineContext, oldState: Scope) {
      oldState.close()
    }

    override fun updateThreadContext(context: CoroutineContext): Scope = otelContext.makeCurrent()
  }

  // regression test for
  // https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/11411
  @ParameterizedTest
  @MethodSource("dispatchersSourceArguments")
  fun `dispatch does not propagate context`(dispatcher: DispatcherWrapper) {
    Assumptions.assumeTrue(dispatcher.dispatcher != Dispatchers.Unconfined)

    runTest(dispatcher) {
      dispatcher.dispatcher.dispatch(coroutineContext) {
        tracer.spanBuilder("dispatched").startSpan().end()
      }
    }

    testing.waitAndAssertTraces(
      { trace ->
        trace.hasSpansSatisfyingExactly({
          it.hasName("parent")
            .hasNoParent()
        })
      },
      { trace ->
        trace.hasSpansSatisfyingExactly({
          it.hasName("dispatched")
            .hasNoParent()
        })
      }
    )
  }
}
