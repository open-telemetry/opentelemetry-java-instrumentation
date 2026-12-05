/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.zio.v2_0

import io.opentelemetry.context.{Context, ContextKey, Scope => OtelScope}
import io.opentelemetry.api.baggage.Baggage
import io.opentelemetry.instrumentation.testing.junit._
import io.opentelemetry.instrumentation.test.utils.GcUtils
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.api.{Test, TestInstance}
import zio._

import java.util.concurrent.{
  CountDownLatch,
  ExecutorService,
  Executors,
  LinkedBlockingQueue,
  ThreadPoolExecutor,
  TimeUnit
}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}
import java.lang.ref.WeakReference

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ZioScopeLifecycleTest {

  @RegisterExtension
  val testing: InstrumentationExtension = AgentInstrumentationExtension.create()

  @Test
  def bridgeScopesResumeOnAnotherWorkerAndUnwindAgentWrappers(): Unit = {
    val key = ContextKey.named[String]("zio-logical-scope")
    val parent = Context.current().`with`(key, "parent")
    val outer = marked(parent.`with`(key, "outer"), "outer")
    val inner = marked(parent.`with`(key, "inner"), "inner")
    val firstWorkerContext =
      marked(Context.root().`with`(key, "first-worker"), "first-worker")
    val secondWorkerContext =
      marked(Context.root().`with`(key, "second-worker"), "second-worker")
    val firstWorkerName = "zio-first|two=first-worker|one=first-worker"
    val secondWorkerName = "zio-second|two=second-worker|one=second-worker"
    val first = new ContextWorker(firstWorkerContext, "zio-first", key)
    val second = new ContextWorker(secondWorkerContext, "zio-second", key)
    val dispatch = new AtomicReference[ExecutorService](first)
    val executor =
      Executor.fromJavaExecutor(task => dispatch.get().execute(task))
    val awaiting = new CountDownLatch(1)
    val openedOn = new AtomicReference[Thread]()
    val outerScope = new AtomicReference[OtelScope]()
    val innerScope = new AtomicReference[OtelScope]()
    try {
      val parentScope = parent.makeCurrent()
      try {
        Unsafe.unsafe { implicit unsafe =>
          val release = Runtime.default.unsafe
            .run(Promise.make[Nothing, Unit])
            .getOrThrowFiberFailure()
          val effect = (
            ZIO.succeed {
              openedOn.set(Thread.currentThread())
              assertThat(Thread.currentThread().getName)
                .isEqualTo(firstWorkerName)
              outerScope.set(outer.makeCurrent())
              innerScope.set(inner.makeCurrent())
              assertThat(Context.current().get(key)).isEqualTo("inner")
              assertThat(Thread.currentThread().getName)
                .endsWith("|two=inner|one=inner")
              val before = Thread.currentThread().getName
              outerScope.get().close()
              assertThat(Thread.currentThread().getName).isEqualTo(before)
              assertThat(Context.current().get(key)).isEqualTo("inner")
              awaiting.countDown()
            } *> release.await *> ZIO.succeed {
              assertThat(Thread.currentThread()).isNotSameAs(openedOn.get())
              assertThat(Thread.currentThread().getName)
                .startsWith("zio-second")
              assertThat(Context.current().get(key)).isEqualTo("inner")
              assertThat(Thread.currentThread().getName)
                .endsWith("|two=inner|one=inner")
              innerScope.get().close()
              val afterInnerClose = Thread.currentThread().getName
              innerScope.get().close()
              assertThat(Thread.currentThread().getName)
                .isEqualTo(afterInnerClose)
              assertThat(Context.current().get(key)).isEqualTo("outer")
              assertThat(Thread.currentThread().getName)
                .endsWith("|two=outer|one=outer")
              val beforeAgentScope = Thread.currentThread().getName
              AgentScopeProbe.run(() => {
                assertThat(Context.current().get(key)).isEqualTo("outer")
                assertThat(Thread.currentThread().getName)
                  .isEqualTo(beforeAgentScope + "|two=outer|one=outer")
                val scope = inner.makeCurrent()
                try {
                  assertThat(Context.current().get(key)).isEqualTo("inner")
                } finally {
                  scope.close()
                }
                assertThat(Context.current().get(key)).isEqualTo("outer")
              })
              assertThat(Thread.currentThread().getName)
                .isEqualTo(beforeAgentScope)
              outerScope.get().close()
              assertThat(Context.current().get(key)).isEqualTo("parent")
            }
          ).onExecutor(executor)
          val fiber = Runtime.default.unsafe.fork(effect)
          try {
            assertThat(awaiting.await(10, TimeUnit.SECONDS)).isTrue()
            first.assertRestored(firstWorkerName, "first-worker")
            val status =
              Runtime.default.unsafe.run(fiber.status).getOrThrowFiberFailure()
            assertThat(status).isInstanceOf(classOf[Fiber.Status.Suspended])
            dispatch.set(second)
            Runtime.default.unsafe
              .run(release.succeed(()))
              .getOrThrowFiberFailure()
            Runtime.default.unsafe.run(fiber.join).getOrThrowFiberFailure()
            first.assertRestored(firstWorkerName, "first-worker")
            second.assertRestored(secondWorkerName, "second-worker")
          } finally {
            Runtime.default.unsafe
              .run(release.succeed(()))
              .getOrThrowFiberFailure()
            Runtime.default.unsafe.run(fiber.interrupt).getOrThrowFiberFailure()
          }
        }
        assertThat(Context.current().get(key)).isEqualTo("parent")
      } finally {
        parentScope.close()
      }
    } finally {
      first.shutdownNow()
      second.shutdownNow()
      assertThat(first.awaitTermination(10, TimeUnit.SECONDS)).isTrue()
      assertThat(second.awaitTermination(10, TimeUnit.SECONDS)).isTrue()
    }
    testing.waitAndAssertTraces(trace =>
      trace.hasSpansSatisfyingExactly(span =>
        span.hasName("ordinary-agent-scope").hasNoParent()
      )
    )
  }

  @Test
  def prematureBridgeCloseDoesNotConsumeHandleWhileAgentScopeIsCurrent()
      : Unit = {
    val key = ContextKey.named[String]("zio-mixed-scope")
    val parent = Context.current().`with`(key, "parent")
    val bridge = marked(parent.`with`(key, "bridge"), "bridge")
    val initialThreadName = Thread.currentThread().getName
    val parentScope = parent.makeCurrent()
    try {
      Unsafe.unsafe { implicit unsafe =>
        Runtime.default.unsafe
          .run(
            ZIO.succeed {
              val bridgeScope = bridge.makeCurrent()
              try {
                val bridgeThreadName = Thread.currentThread().getName
                assertThat(Context.current().get(key)).isEqualTo("bridge")
                assertThat(bridgeThreadName)
                  .isEqualTo(initialThreadName + "|two=bridge|one=bridge")
                AgentScopeProbe.run(() => {
                  val childThreadName = Thread.currentThread().getName
                  assertThat(Context.current().get(key)).isEqualTo("bridge")
                  assertThat(childThreadName)
                    .isEqualTo(bridgeThreadName + "|two=bridge|one=bridge")
                  bridgeScope.close()
                  assertThat(Context.current().get(key)).isEqualTo("bridge")
                  assertThat(Thread.currentThread().getName)
                    .isEqualTo(childThreadName)
                })
                assertThat(Context.current().get(key)).isEqualTo("bridge")
                assertThat(Thread.currentThread().getName)
                  .isEqualTo(bridgeThreadName)
                bridgeScope.close()
                assertThat(Context.current().get(key)).isEqualTo("parent")
                assertThat(Thread.currentThread().getName)
                  .isEqualTo(initialThreadName)
              } finally {
                bridgeScope.close()
              }
            }
          )
          .getOrThrowFiberFailure()
      }
    } finally {
      parentScope.close()
    }
    testing.waitAndAssertTraces(trace =>
      trace.hasSpansSatisfyingExactly(span =>
        span.hasName("ordinary-agent-scope").hasNoParent()
      )
    )
  }

  @Test
  def sameContextShadedScopesCloseInLifoOrder(): Unit = {
    val key = ContextKey.named[String]("zio-same-context-scope")
    val parent = Context.current().`with`(key, "parent")
    val bridge = marked(parent.`with`(key, "bridge"), "same-context")
    val initialThreadName = Thread.currentThread().getName
    val parentScope = parent.makeCurrent()
    try {
      Unsafe.unsafe { implicit unsafe =>
        Runtime.default.unsafe
          .run(
            ZIO.succeed {
              val bridgeScope = bridge.makeCurrent()
              try {
                val bridgeThreadName = Thread.currentThread().getName
                assertThat(bridgeThreadName)
                  .isEqualTo(
                    initialThreadName + "|two=same-context|one=same-context"
                  )
                assertThat(Context.current().get(key)).isEqualTo("bridge")
                assertThat(Thread.currentThread().getName)
                  .isEqualTo(bridgeThreadName)
                bridgeScope.close()
                assertThat(Context.current().get(key)).isEqualTo("parent")
                assertThat(Thread.currentThread().getName)
                  .isEqualTo(initialThreadName)
              } finally {
                bridgeScope.close()
              }
            }
          )
          .getOrThrowFiberFailure()
      }
    } finally {
      parentScope.close()
    }
  }

  @Test
  def nestedInlineEvaluationsRestoreTheOuterOwnerAndWrappers(): Unit = {
    val key = ContextKey.named[String]("zio-nested-evaluation")
    val initial = Context.current().get(key)
    val outer = marked(Context.current().`with`(key, "outer"), "outer")
    val inner = marked(Context.current().`with`(key, "inner"), "inner")
    val abandoned = new AtomicReference[OtelScope]()
    val before = Thread.currentThread().getName
    Unsafe.unsafe { implicit unsafe =>
      val supervised = Runtime.default.unsafe
        .run(ZIO.runtime[Any].supervised(Supervisor.none))
        .getOrThrowFiberFailure()
      val supervisorRef = supervised.fiberRefs.fiberRefs
        .find(ref =>
          supervised.fiberRefs
            .get(ref.asInstanceOf[FiberRef[Any]])
            .exists(_.isInstanceOf[Supervisor[_]])
        )
        .get
        .asInstanceOf[FiberRef[Supervisor[Any]]]
      val untracked = Runtime(
        supervised.environment,
        supervised.fiberRefs.updatedAs(FiberId.Runtime(0, 0L, Trace.empty))(
          supervisorRef,
          Supervisor.none
        ),
        supervised.runtimeFlags
      )
      Runtime.default.unsafe
        .run(
          ZIO.succeed {
            val outerScope = outer.makeCurrent()
            try {
              val outerThread = Thread.currentThread()
              val outerName = outerThread.getName
              assertThat(outerName).endsWith("|two=outer|one=outer")
              Runtime.default.unsafe
                .run(ZIO.succeed {
                  assertThat(Thread.currentThread()).isSameAs(outerThread)
                  abandoned.set(inner.makeCurrent())
                  val innerName = Thread.currentThread().getName
                  outerScope.close()
                  assertThat(Thread.currentThread().getName)
                    .isEqualTo(innerName)
                  assertThat(Context.current().get(key)).isEqualTo("inner")
                })
                .getOrThrowFiberFailure()
              assertThat(Context.current().get(key)).isEqualTo("outer")
              assertThat(outerThread.getName).isEqualTo(outerName)
              abandoned.get().close()
              assertThat(outerThread.getName).isEqualTo(outerName)
              untracked.unsafe
                .run(ZIO.succeed {
                  assertThat(Thread.currentThread()).isSameAs(outerThread)
                  val ordinary = inner.makeCurrent()
                  ordinary.close()
                  outerScope.close()
                  assertThat(Context.current().get(key)).isEqualTo("outer")
                  assertThat(outerThread.getName).isEqualTo(outerName)
                })
                .getOrThrowFiberFailure()
              val next = inner.makeCurrent()
              next.close()
              assertThat(Context.current().get(key)).isEqualTo("outer")
              assertThat(outerThread.getName).isEqualTo(outerName)
            } finally {
              outerScope.close()
            }
            assertThat(Context.current().get(key)).isEqualTo(initial)
          }
        )
        .getOrThrowFiberFailure()
    }
    assertThat(Context.current().get(key)).isEqualTo(initial)
    assertThat(Thread.currentThread().getName).isEqualTo(before)
  }

  @Test
  def forkInheritsContextWithoutSharingScopeOwnershipAndCompletionClearsScopes()
      : Unit = {
    val key = ContextKey.named[String]("zio-inherited-scope")
    val outer = marked(Context.current().`with`(key, "outer"), "outer")
    val abandoned = new AtomicReference[OtelScope]()
    val parentScope = new AtomicReference[OtelScope]()
    val worker = Executors.newSingleThreadExecutor(task =>
      new Thread(task, "zio-inheritance")
    )
    try {
      Unsafe.unsafe { implicit unsafe =>
        Runtime.default.unsafe
          .run(
            (for {
              release <- Promise.make[Nothing, Unit]
              _ <- ZIO.succeed(parentScope.set(outer.makeCurrent()))
              child <- (release.await *> ZIO.succeed {
                assertThat(Context.current().get(key)).isEqualTo("outer")
                parentScope.get().close()
                assertThat(Context.current().get(key)).isEqualTo("outer")
                abandoned.set(
                  marked(
                    Context.current().`with`(key, "abandoned"),
                    "abandoned"
                  ).makeCurrent()
                )
              }).fork
              _ <- ZIO.succeed {
                parentScope.get().close()
                assertThat(Context.current().get(key)).isNull()
              }
              _ <- release.succeed(())
              _ <- child.join
              _ <- ZIO.succeed {
                assertThat(Context.current().get(key)).isNull()
                val before = Thread.currentThread().getName
                abandoned.get().close()
                assertThat(Thread.currentThread().getName).isEqualTo(before)
              }
            } yield ()).onExecutor(Executor.fromJavaExecutor(worker))
          )
          .getOrThrowFiberFailure()
      }
      assertWorkerRestored(worker, "zio-inheritance", key)
    } finally {
      worker.shutdownNow()
      assertThat(worker.awaitTermination(10, TimeUnit.SECONDS)).isTrue()
    }
  }

  @Test
  def ordinaryScopesOutsideEvaluationUseTheAgentWrapperChain(): Unit = {
    val key = ContextKey.named[String]("zio-outside-evaluation")
    val initial = Context.current().get(key)
    val before = Thread.currentThread().getName
    val outer =
      marked(Context.current().`with`(key, "outer"), "outer").makeCurrent()
    try {
      assertThat(Context.current().get(key)).isEqualTo("outer")
      assertThat(Thread.currentThread().getName)
        .isEqualTo(before + "|two=outer|one=outer")
      val inner =
        marked(Context.current().`with`(key, "inner"), "inner").makeCurrent()
      try {
        assertThat(Context.current().get(key)).isEqualTo("inner")
      } finally {
        inner.close()
      }
      assertThat(Context.current().get(key)).isEqualTo("outer")
      assertThat(Thread.currentThread().getName)
        .isEqualTo(before + "|two=outer|one=outer")
    } finally {
      outer.close()
    }
    assertThat(Context.current().get(key)).isEqualTo(initial)
    assertThat(Thread.currentThread().getName).isEqualTo(before)
  }

  @Test
  def scopesSurviveWindDownWhileAwaitingAnInterruptedChild(): Unit = {
    val key = ContextKey.named[String]("zio-wind-down")
    val outer = marked(Context.current().`with`(key, "outer"), "outer")
    val first = Executors.newSingleThreadExecutor(task =>
      new Thread(task, "zio-wind-down-first")
    )
    val second = Executors.newSingleThreadExecutor(task =>
      new Thread(task, "zio-wind-down-second")
    )
    val dispatch = new AtomicReference[ExecutorService](first)
    val executor =
      Executor.fromJavaExecutor(task => dispatch.get().execute(task))
    val finalizingChild = new CountDownLatch(1)
    val observed = new AtomicReference[String]()
    val observerCalled = new CountDownLatch(1)
    try {
      Unsafe.unsafe { implicit unsafe =>
        val release = Runtime.default.unsafe
          .run(Promise.make[Nothing, Unit])
          .getOrThrowFiberFailure()
        val effect = (for {
          started <- Promise.make[Nothing, Unit]
          _ <- (started.succeed(()) *> ZIO.never)
            .ensuring(
              ZIO.succeed(finalizingChild.countDown()) *> release.await
            )
            .fork
          _ <- started.await
          _ <- ZIO.succeed(outer.makeCurrent())
        } yield ()).onExecutor(executor)
        val fiber = Runtime.default.unsafe.fork(effect)
        try {
          assertThat(finalizingChild.await(10, TimeUnit.SECONDS)).isTrue()
          assertWorkerRestored(first, "zio-wind-down-first", key)
          fiber.unsafe.addObserver(_ => {
            observed.set(Context.current().get(key))
            observerCalled.countDown()
          })
          dispatch.set(second)
          Runtime.default.unsafe
            .run(release.succeed(()))
            .getOrThrowFiberFailure()
          Runtime.default.unsafe.run(fiber.join).getOrThrowFiberFailure()
          assertThat(observerCalled.await(10, TimeUnit.SECONDS)).isTrue()
          assertThat(observed.get()).isEqualTo("outer")
          assertWorkerRestored(first, "zio-wind-down-first", key)
          assertWorkerRestored(second, "zio-wind-down-second", key)
        } finally {
          Runtime.default.unsafe
            .run(release.succeed(()))
            .getOrThrowFiberFailure()
          Runtime.default.unsafe.run(fiber.interrupt).getOrThrowFiberFailure()
        }
      }
    } finally {
      first.shutdownNow()
      second.shutdownNow()
      assertThat(first.awaitTermination(10, TimeUnit.SECONDS)).isTrue()
      assertThat(second.awaitTermination(10, TimeUnit.SECONDS)).isTrue()
    }
  }

  @Test
  def completedEscapedHandlesDoNotRetainAttachedOrPreviousContexts(): Unit = {
    val retained = new AtomicReference[List[OtelScope]]()
    val references = completeWithAbandonedScopes(retained)
    references.foreach(reference =>
      GcUtils.awaitGc(reference, java.time.Duration.ofSeconds(10))
    )
    retained.get().reverse.foreach(_.close())
  }

  @Test
  def supervisorFailureAfterCompletionReleasesEscapedContexts(): Unit = {
    val retained = new AtomicReference[List[OtelScope]]()
    val references = completeWithAbandonedScopesBeforeSupervisorFailure(
      retained,
      observerThrows = false
    )
    references.foreach(reference =>
      GcUtils.awaitGc(reference, java.time.Duration.ofSeconds(10))
    )
    retained.get().reverse.foreach(_.close())
  }

  @Test
  def observerAndSupervisorFailuresAfterCompletionReleaseEscapedContexts()
      : Unit = {
    val retained = new AtomicReference[List[OtelScope]]()
    val references = completeWithAbandonedScopesBeforeSupervisorFailure(
      retained,
      observerThrows = true
    )
    references.foreach(reference =>
      GcUtils.awaitGc(reference, java.time.Duration.ofSeconds(10))
    )
    retained.get().reverse.foreach(_.close())
  }

  private def completeWithAbandonedScopesBeforeSupervisorFailure(
      retained: AtomicReference[List[OtelScope]],
      observerThrows: Boolean
  ): List[WeakReference[AnyRef]] = {
    val key = ContextKey.named[AnyRef]("zio-supervisor-retained-context")
    val previous = new Object()
    val attached = new Object()
    val observerCalls = new AtomicInteger()
    val observerContext = new AtomicReference[AnyRef]()
    val suspendContext = new AtomicReference[AnyRef]()
    val thrownOnWorker = new AtomicReference[Throwable]()
    val workerFailed = new CountDownLatch(1)
    val worker = Executors.newSingleThreadExecutor()
    val executor = Executor.fromJavaExecutor(task =>
      worker.execute(() =>
        try {
          task.run()
        } catch {
          case error: Throwable =>
            thrownOnWorker.set(error)
            workerFailed.countDown()
        }
      )
    )
    var target: Fiber.Runtime[_, _] = null
    val body = ZIO.succeed {
      val outer = Context.current().`with`(key, previous).makeCurrent()
      val inner = Context.current().`with`(key, attached).makeCurrent()
      retained.set(List(outer, inner))
      if (observerThrows) {
        Unsafe.unsafe { implicit unsafe =>
          target.unsafe.addObserver(_ => {
            observerContext.set(Context.current().get(key))
            if (observerCalls.getAndIncrement() == 0) {
              throw new IllegalStateException("observer failure")
            }
          })
        }
      }
    }
    val effect = if (observerThrows) body.onExecutor(executor) else body
    val callbackFailure = new IllegalStateException(
      "supervisor onSuspend failure"
    )
    val supervisor = new Supervisor[Unit] {
      override def value(implicit trace: Trace): UIO[Unit] = ZIO.unit

      override def onStart[R, E, A](
          environment: ZEnvironment[R],
          started: ZIO[R, E, A],
          parent: Option[Fiber.Runtime[Any, Any]],
          fiber: Fiber.Runtime[E, A]
      )(implicit unsafe: Unsafe): Unit = {
        if (started eq effect) {
          target = fiber
        }
      }

      override def onEnd[R, E, A](
          value: Exit[E, A],
          fiber: Fiber.Runtime[E, A]
      )(implicit unsafe: Unsafe): Unit = ()

      override def onSuspend[E, A](
          fiber: Fiber.Runtime[E, A]
      )(implicit unsafe: Unsafe): Unit = {
        if ((fiber eq target) && (!observerThrows || observerCalls.get() > 0)) {
          suspendContext.set(Context.current().get(key))
          throw callbackFailure
        }
      }
    }

    Unsafe.unsafe { implicit unsafe =>
      val runtime = Runtime.unsafe.fromLayer(Runtime.addSupervisor(supervisor))
      var thrown: Throwable = null
      try {
        if (observerThrows) {
          runtime.unsafe.fork(effect)
          assertThat(workerFailed.await(10, TimeUnit.SECONDS)).isTrue()
          thrown = thrownOnWorker.get()
        } else {
          runtime.unsafe.run(effect)
        }
      } catch {
        case error: Throwable => thrown = error
      } finally {
        runtime.unsafe.shutdown()
        worker.shutdownNow()
        assertThat(worker.awaitTermination(10, TimeUnit.SECONDS)).isTrue()
      }
      assertThat(thrown).isSameAs(callbackFailure)
      assertThat(suspendContext.get()).isSameAs(attached)
      if (observerThrows) {
        assertThat(observerCalls.get()).isGreaterThanOrEqualTo(1)
        assertThat(observerContext.get()).isSameAs(attached)
      }
    }

    List(
      new WeakReference[AnyRef](previous),
      new WeakReference[AnyRef](attached)
    )
  }

  private def completeWithAbandonedScopes(
      retained: AtomicReference[List[OtelScope]]
  ): List[WeakReference[AnyRef]] = {
    val key = ContextKey.named[AnyRef]("zio-retained-context")
    val previous = new Object()
    val attached = new Object()
    Unsafe.unsafe { implicit unsafe =>
      Runtime.default.unsafe
        .run(ZIO.succeed {
          val outer = Context.current().`with`(key, previous).makeCurrent()
          val inner = Context.current().`with`(key, attached).makeCurrent()
          retained.set(List(outer, inner))
        })
        .getOrThrowFiberFailure()
    }
    List(
      new WeakReference[AnyRef](previous),
      new WeakReference[AnyRef](attached)
    )
  }

  private def marked(context: Context, value: String): Context =
    Baggage.builder().put("zio-wrapper", value).build().storeInContext(context)

  private def assertWorkerRestored(
      worker: ExecutorService,
      name: String,
      key: ContextKey[String]
  ): Unit = {
    val scope = Context.root().makeCurrent()
    try {
      worker
        .submit(new Runnable {
          override def run(): Unit = {
            assertThat(Context.current().get(key)).isNull()
            assertThat(Thread.currentThread().getName).isEqualTo(name)
          }
        })
        .get(10, TimeUnit.SECONDS)
    } finally {
      scope.close()
    }
  }

  private class ContextWorker(
      context: Context,
      name: String,
      key: ContextKey[String]
  ) extends ThreadPoolExecutor(
        1,
        1,
        0,
        TimeUnit.SECONDS,
        new LinkedBlockingQueue[Runnable](),
        task => new Thread(context.wrap(task), name)
      ) {
    private val observations = new LinkedBlockingQueue[(String, String)]()
    private var probeRan = false

    override def afterExecute(task: Runnable, error: Throwable): Unit = {
      if (probeRan) {
        probeRan = false
        observations.offer(
          (Context.current().get(key), Thread.currentThread().getName)
        )
      }
    }

    def assertRestored(expectedName: String, expectedValue: String): Unit = {
      // Executor instrumentation closes the submitted task's captured context before
      // afterExecute; observing inside the task would instead see the submitter's context.
      submit(new Runnable {
        override def run(): Unit = probeRan = true
      }).get(10, TimeUnit.SECONDS)
      val observed = observations.poll(10, TimeUnit.SECONDS)
      assertThat(observed).isNotNull()
      assertThat(observed._1).isEqualTo(expectedValue)
      assertThat(observed._2).isEqualTo(expectedName)
    }
  }

  @Test
  def appendedSupervisorCanCloseItsScopeOnSuspend(): Unit = {
    val key = ContextKey.named[String]("zio-supervisor")
    val parent = Context.current().`with`(key, "parent")
    val application = parent.`with`(key, "application")
    val effect = ZIO.succeed(Context.current().get(key))
    var target: Fiber.Runtime[_, _] = null
    var resumed: String = null
    var suspending: String = null
    var suspended: String = null
    var scope: OtelScope = null
    val supervisor = new Supervisor[Unit] {
      override def value(implicit trace: Trace): UIO[Unit] = ZIO.unit

      override def onStart[R, E, A](
          environment: ZEnvironment[R],
          started: ZIO[R, E, A],
          parent: Option[Fiber.Runtime[Any, Any]],
          fiber: Fiber.Runtime[E, A]
      )(implicit unsafe: Unsafe): Unit = {
        if (started eq effect) {
          target = fiber
        }
      }

      override def onEnd[R, E, A](
          value: Exit[E, A],
          fiber: Fiber.Runtime[E, A]
      )(implicit unsafe: Unsafe): Unit = ()

      override def onResume[E, A](
          fiber: Fiber.Runtime[E, A]
      )(implicit unsafe: Unsafe): Unit = {
        if (fiber eq target) {
          resumed = Context.current().get(key)
          scope = application.makeCurrent()
        }
      }

      override def onSuspend[E, A](
          fiber: Fiber.Runtime[E, A]
      )(implicit unsafe: Unsafe): Unit = {
        if (fiber eq target) {
          suspending = Context.current().get(key)
          scope.close()
          suspended = Context.current().get(key)
        }
      }
    }

    Unsafe.unsafe { implicit unsafe =>
      val runtime = Runtime.unsafe.fromLayer(Runtime.addSupervisor(supervisor))
      try {
        val parentScope = parent.makeCurrent()
        try {
          val evaluated = runtime.unsafe
            .run(effect)
            .getOrThrowFiberFailure()

          assertThat(resumed).isEqualTo("parent")
          assertThat(evaluated).isEqualTo("application")
          assertThat(suspending).isEqualTo("application")
          assertThat(suspended).isEqualTo("parent")
          assertThat(Context.current().get(key)).isEqualTo("parent")
        } finally {
          parentScope.close()
        }
      } finally {
        runtime.unsafe.shutdown()
      }
    }
  }

  @Test
  def completionObserverSeesInheritedContextAndWorkerContextIsRestored()
      : Unit = {
    val key = ContextKey.named[String]("zio")
    val workerContext = Context.root().`with`(key, "worker")
    val worker =
      Executors.newSingleThreadExecutor(task =>
        new Thread(workerContext.wrap(task))
      )
    val executor = Executor.fromJavaExecutor(worker)
    val parent = Context.current().`with`(key, "parent")
    val observed = new AtomicReference[String]()
    val observerCalled = new CountDownLatch(1)
    try {
      val scope = parent.makeCurrent()
      try {
        Unsafe.unsafe { implicit unsafe =>
          Runtime.default.unsafe
            .run(
              (for {
                release <- Promise.make[Nothing, Unit]
                fiber <- (release.await *> ZIO.yieldNow *> ZIO.fail(
                  "failure"
                )).fork
                _ <- ZIO.succeed {
                  fiber.unsafe
                    .addObserver(_ => {
                      observed.set(Context.current().get(key))
                      observerCalled.countDown()
                    })
                }
                _ <- release.succeed(())
                _ <- fiber.await
              } yield ())
                .onExecutor(executor)
                .timeoutFailCause(
                  Cause.die(new AssertionError("Fiber did not complete"))
                )(Duration.fromSeconds(10))
            )
            .getOrThrowFiberFailure()
        }

        assertThat(observerCalled.await(10, TimeUnit.SECONDS)).isTrue()
        assertThat(observed.get()).isEqualTo("parent")
        assertThat(Context.current().get(key)).isEqualTo("parent")
      } finally {
        scope.close()
      }

      worker
        .submit(new Runnable {
          override def run(): Unit =
            assertThat(Context.current().get(key)).isEqualTo("worker")
        })
        .get(10, TimeUnit.SECONDS)
    } finally {
      worker.shutdownNow()
      assertThat(worker.awaitTermination(10, TimeUnit.SECONDS)).isTrue()
    }
  }
}
