/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.finatra.v18_9

import com.twitter.finagle.http.Request
import com.twitter.finatra.http.HttpServer
import com.twitter.finatra.http.filters.ExceptionMappingFilter
import com.twitter.finatra.http.routing.HttpRouter

import java.util.concurrent.{CountDownLatch, TimeUnit}

class FinatraServer extends HttpServer {

  private val latch = new CountDownLatch(1)

  override protected def configureHttp(router: HttpRouter): Unit = {
    router
      .filter[ExceptionMappingFilter[Request]]
      .add[FinatraController]
      .exceptionMapper[ResponseSettingExceptionMapper]
  }

  protected override def postWarmup(): Unit = {
    super.postWarmup()
    latch.countDown()
  }

  def awaitReady(): FinatraServer = {
    if (!latch.await(1, TimeUnit.MINUTES)) {
      throw new IllegalStateException(
        "Timed out waiting for Finatra server startup"
      )
    }
    this
  }
}
