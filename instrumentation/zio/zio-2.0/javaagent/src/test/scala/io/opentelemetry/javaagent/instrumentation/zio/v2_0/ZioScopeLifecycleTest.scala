/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.zio.v2_0

import io.opentelemetry.context.{Context, ContextKey, Scope => OtelScope}
import io.opentelemetry.instrumentation.testing.junit._
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.api.{Test, TestInstance}
import zio._

import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.AtomicReference

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ZioScopeLifecycleTest {

  @RegisterExtension
  val testing: InstrumentationExtension = AgentInstrumentationExtension.create()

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
