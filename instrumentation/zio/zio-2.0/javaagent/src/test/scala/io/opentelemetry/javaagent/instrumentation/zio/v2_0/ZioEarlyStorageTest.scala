/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.zio.v2_0

import io.opentelemetry.context.{Context, ContextKey, Scope => OtelScope}
import io.opentelemetry.instrumentation.testing.junit._
import io.opentelemetry.javaagent.testing.common.AgentClassLoaderAccess
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.api.{Test, TestInstance}
import zio._

import java.lang.invoke.{MethodHandles, MethodType}
import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.AtomicReference

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfSystemProperty(
  named = "otel.javaagent.testing.fiber-storage-probe",
  matches = "true"
)
class ZioEarlyStorageTest {
  @RegisterExtension
  val testing: InstrumentationExtension = AgentInstrumentationExtension.create()

  @Test
  def earlyCustomizerPreservesWorkerWrapperAcrossFibers(): Unit = {
    val probe = AgentClassLoaderAccess.loadClass(
      "io.opentelemetry.javaagent.testing.exporter.FiberStorageTestingCustomizer"
    )
    val lookup = MethodHandles.publicLookup()
    val isBound =
      lookup.findStatic(
        probe,
        "isBound",
        MethodType.methodType(java.lang.Boolean.TYPE)
      )
    val hasAttached = lookup.findStatic(
      probe,
      "hasAttachedContext",
      MethodType.methodType(java.lang.Boolean.TYPE)
    )
    def assertBound(): Unit =
      assertThat(isBound.invokeWithArguments().asInstanceOf[Boolean]).isTrue()
    def assertWorkerRestored(): Unit = {
      assertThat(hasAttached.invokeWithArguments().asInstanceOf[Boolean])
        .isFalse()
      assertBound()
    }

    val workerA = Executors.newSingleThreadExecutor()
    val workerB = Executors.newSingleThreadExecutor()
    val key = ContextKey.named[String]("early-storage")
    val parent = Context.current().`with`(key, "parent")
    val child = parent.`with`(key, "child")
    val scope = new AtomicReference[OtelScope]()
    val resume = new AtomicReference[UIO[Unit] => Unit]()
    val opened = new CountDownLatch(1)
    val runtime = Runtime.default
    try {
      val parentScope = parent.makeCurrent()
      try {
        Unsafe.unsafe { implicit unsafe =>
          val fiberA = runtime.unsafe.fork(
            (ZIO.succeed {
              assertThat(Context.current().get(key)).isEqualTo("parent")
              assertBound()
              scope.set(child.makeCurrent())
              assertThat(Context.current().get(key)).isEqualTo("child")
              assertBound()
              opened.countDown()
            } *> ZIO.async[Any, Nothing, Unit](callback =>
              resume.set(callback)
            ) *>
              ZIO
                .succeed {
                  assertThat(Context.current().get(key)).isEqualTo("child")
                  assertBound()
                  scope.get().close()
                  assertThat(Context.current().get(key)).isEqualTo("parent")
                  assertBound()
                }
                .onExecutor(Executor.fromJavaExecutor(workerB)))
              .onExecutor(Executor.fromJavaExecutor(workerA))
          )
          assertThat(opened.await(10, TimeUnit.SECONDS)).isTrue()
          workerA
            .submit(new Runnable {
              override def run(): Unit = {
                assertThat(Context.current().get(key)).isNull()
                assertWorkerRestored()
              }
            })
            .get(10, TimeUnit.SECONDS)

          val fiberB = runtime.unsafe.fork(
            ZIO
              .succeed {
                assertThat(Context.current().get(key)).isEqualTo("parent")
                assertBound()
              }
              .onExecutor(Executor.fromJavaExecutor(workerA))
          )
          runtime.unsafe
            .run(fiberB.await)
            .getOrThrowFiberFailure()
            .getOrThrowFiberFailure()
          workerA
            .submit(new Runnable {
              override def run(): Unit = assertWorkerRestored()
            })
            .get(10, TimeUnit.SECONDS)
          resume.get()(ZIO.unit)
          runtime.unsafe
            .run(fiberA.await)
            .getOrThrowFiberFailure()
            .getOrThrowFiberFailure()
          workerB
            .submit(new Runnable {
              override def run(): Unit = {
                assertThat(Context.current().get(key)).isNull()
                assertWorkerRestored()
              }
            })
            .get(10, TimeUnit.SECONDS)
        }
      } finally {
        parentScope.close()
      }
    } finally {
      workerA.shutdownNow()
      workerB.shutdownNow()
    }
  }
}
