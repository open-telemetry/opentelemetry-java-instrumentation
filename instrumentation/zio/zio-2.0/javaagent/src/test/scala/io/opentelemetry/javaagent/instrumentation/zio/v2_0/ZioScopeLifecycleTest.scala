/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.zio.v2_0

import io.opentelemetry.context.{Context, ContextKey, Scope => OtelScope}
import io.opentelemetry.instrumentation.testing.junit._
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.api.parallel.{ResourceLock, Resources}
import org.junit.jupiter.api.{Test, TestInstance}
import zio._

import java.io.{ByteArrayOutputStream, PrintStream}
import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.AtomicReference

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ZioScopeLifecycleTest {

  @RegisterExtension
  val testing: InstrumentationExtension = AgentInstrumentationExtension.create()

  @Test
  def applicationScopeClosesOnAnotherWorker(): Unit = {
    val openingWorker = Executors.newSingleThreadExecutor()
    val closingWorker = Executors.newSingleThreadExecutor()
    val key = ContextKey.named[String]("zio-migration")
    val application = Context.root().`with`(key, "application")
    try {
      Unsafe.unsafe { implicit unsafe =>
        Runtime.default.unsafe
          .run(
            ZIO
              .succeed((application.makeCurrent(), Thread.currentThread()))
              .flatMap { case (scope, openingThread) =>
                (ZIO.yieldNow *> ZIO.succeed {
                  assertThat(Thread.currentThread()).isNotSameAs(openingThread)
                  assertThat(Context.current().get(key))
                    .isEqualTo("application")
                  scope.close()
                  assertThat(Context.current().get(key)).isNull()
                }).onExecutor(Executor.fromJavaExecutor(closingWorker))
              }
              .onExecutor(Executor.fromJavaExecutor(openingWorker))
          )
          .getOrThrowFiberFailure()
      }
    } finally {
      openingWorker.shutdownNow()
      closingWorker.shutdownNow()
    }
  }

  @Test
  def openFiberScopeIsInheritedAcrossSuspendAndWorkerMigration(): Unit = {
    val openingWorker = Executors.newSingleThreadExecutor()
    val closingWorker = Executors.newSingleThreadExecutor()
    val openingThread = new AtomicReference[Thread]()
    val resumeFiber = new AtomicReference[UIO[Unit] => Unit]()
    val scope = new AtomicReference[OtelScope]()
    val opened = new CountDownLatch(1)
    val fiberACompleted = new CountDownLatch(1)
    val fiberBCompleted = new CountDownLatch(1)
    val key = ContextKey.named[String]("zio-suspended-scope")
    val parent = Context.current().`with`(key, "parent")
    val fiberContext = parent.`with`(key, "fiber")
    val runtime = Runtime.default

    val effect =
      ZIO.succeed {
        openingThread.set(Thread.currentThread())
        scope.set(fiberContext.makeCurrent())
        opened.countDown()
      } *> ZIO.async[Any, Nothing, Unit] { callback =>
        resumeFiber.set(callback)
      } *> ZIO
        .succeed {
          assertThat(Thread.currentThread()).isNotSameAs(openingThread.get())
          assertThat(Context.current().get(key)).isEqualTo("fiber")
          scope.get().close()
          assertThat(Context.current().get(key)).isEqualTo("parent")
        }
        .onExecutor(Executor.fromJavaExecutor(closingWorker))

    try {
      val parentScope = parent.makeCurrent()
      try {
        Unsafe.unsafe { implicit unsafe =>
          val fiberA =
            runtime.unsafe.fork(
              effect.onExecutor(Executor.fromJavaExecutor(openingWorker))
            )
          fiberA.unsafe.addObserver(_ => fiberACompleted.countDown())
          assertThat(opened.await(10, TimeUnit.SECONDS)).isTrue()

          val fiberB = runtime.unsafe.fork(
            ZIO
              .succeed {
                assertThat(Thread.currentThread()).isSameAs(openingThread.get())
                assertThat(Context.current().get(key)).isEqualTo("parent")
              }
              .onExecutor(Executor.fromJavaExecutor(openingWorker))
          )
          fiberB.unsafe.addObserver(_ => fiberBCompleted.countDown())
          assertThat(fiberBCompleted.await(10, TimeUnit.SECONDS)).isTrue()
          runtime.unsafe
            .run(fiberB.await)
            .getOrThrowFiberFailure()
            .getOrThrowFiberFailure()

          resumeFiber.get()(ZIO.unit)
          assertThat(fiberACompleted.await(10, TimeUnit.SECONDS)).isTrue()
          runtime.unsafe
            .run(fiberA.await)
            .getOrThrowFiberFailure()
            .getOrThrowFiberFailure()
        }
      } finally {
        parentScope.close()
      }
    } finally {
      openingWorker.shutdownNow()
      closingWorker.shutdownNow()
    }
  }

  @Test
  @ResourceLock(Resources.SYSTEM_ERR)
  def reportsOpeningSiteAfterCompletionObserversButNotWhileSuspended(): Unit = {
    val worker = Executors.newSingleThreadExecutor()
    val warning = "Fiber completed with an open OpenTelemetry context scope"
    val stderr = new ByteArrayOutputStream()
    val capture = new PrintStream(stderr, true, UTF_8.name())
    val previousStderr = java.lang.System.err
    val observerOutput = new AtomicReference[String]()
    val resume = new AtomicReference[UIO[Unit] => Unit]()
    val suspended = new CountDownLatch(1)
    val key = ContextKey.named[String]("zio-leak")

    def openScope(): OtelScope =
      Context.root().`with`(key, "leaked").makeCurrent()

    def awaitWorker(): Unit = {
      worker
        .submit(new Runnable {
          override def run(): Unit =
            assertThat(Context.current().get(key)).isNull()
        })
        .get(10, TimeUnit.SECONDS)
    }

    java.lang.System.setErr(capture)
    try {
      Unsafe.unsafe { implicit unsafe =>
        val effect = ZIO.succeed(openScope()) *> ZIO.async[Any, Nothing, Unit] {
          callback =>
            resume.set(callback)
            suspended.countDown()
        }
        val runtime = Runtime.default
        val fiber = runtime.unsafe.fork(
          effect.onExecutor(Executor.fromJavaExecutor(worker))
        )
        assertThat(suspended.await(10, TimeUnit.SECONDS)).isTrue()
        awaitWorker()
        assertThat(stderr.toString(UTF_8.name())).doesNotContain(warning)

        fiber.unsafe.addObserver(_ =>
          observerOutput.set(stderr.toString(UTF_8.name()))
        )
        resume.get()(ZIO.unit)
        runtime.unsafe
          .run(fiber.await.timeout(Duration.fromSeconds(10)))
          .getOrThrowFiberFailure() match {
          case Some(exit) => exit.getOrThrowFiberFailure()
          case None       => throw new AssertionError("Fiber did not complete")
        }
        awaitWorker()
      }
      assertThat(observerOutput.get()).doesNotContain(warning)
      assertThat(stderr.toString(UTF_8.name()))
        .contains(
          warning,
          "Scope opened here",
          "ZioScopeLifecycleTest.openScope"
        )
    } finally {
      java.lang.System.setErr(previousStderr)
      capture.close()
      worker.shutdownNow()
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
                  fiber
                    .asInstanceOf[Fiber.Runtime[String, Nothing]]
                    .unsafe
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
