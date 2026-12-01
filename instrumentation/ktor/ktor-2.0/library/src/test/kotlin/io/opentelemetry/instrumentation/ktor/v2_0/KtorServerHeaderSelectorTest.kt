/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.ktor.v2_0

import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.instrumentation.api.config.IncludeExclude
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpServerUsingTest
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerInstrumentationExtension
import io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint
import io.opentelemetry.testing.internal.armeria.common.AggregatedHttpRequest
import io.opentelemetry.testing.internal.armeria.common.HttpMethod
import io.opentelemetry.testing.internal.armeria.common.RequestHeaders
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import java.util.concurrent.TimeUnit

class KtorServerHeaderSelectorTest : AbstractHttpServerUsingTest<ApplicationEngine>() {

  private val endpoint = ServerEndpoint.CAPTURE_HEADERS

  private var configureHeaders: (KtorServerTelemetryBuilder) -> Unit = {}

  companion object {
    @JvmStatic
    @RegisterExtension
    private val testing: InstrumentationExtension = HttpServerInstrumentationExtension.forLibrary()
  }

  override fun getContextPath() = ""

  override fun setupServer(): ApplicationEngine = embeddedServer(Netty, port = port) {
    install(KtorServerTelemetry) {
      openTelemetry(testing.openTelemetry)
      configureHeaders(this)
    }

    routing {
      get(endpoint.path) {
        call.response.header("X-Test-Response", "response-value")
        call.respondText(endpoint.body)
      }
    }
  }.start()

  override fun stopServer(server: ApplicationEngine) {
    server.stop(0, 10, TimeUnit.SECONDS)
  }

  @Test
  fun capturesHeadersConfiguredByName() {
    val attributes = captureAttributes { telemetry ->
      telemetry.requestHeaders(IncludeExclude.builder().setIncluded("X-Test-Request", "Authorization").build())
      telemetry.responseHeaders(IncludeExclude.builder().setIncluded("X-Test-Response").build())
    }

    assertThat(attributes.get(AttributeKey.stringArrayKey("http.request.header.x-test-request"))).containsExactly("request-value")
    assertThat(attributes.get(AttributeKey.stringArrayKey("http.response.header.x-test-response"))).containsExactly("response-value")
    assertThat(attributes.get(AttributeKey.stringArrayKey("http.request.header.authorization"))).containsExactly("secret-value")
  }

  @Test
  fun capturesOnlyConfiguredHeaders() {
    val attributes = captureAttributes { telemetry ->
      telemetry.requestHeaders(IncludeExclude.builder().setIncluded("X-Test-Request").build())
    }

    assertThat(attributes.get(AttributeKey.stringArrayKey("http.request.header.authorization"))).isNull()
    assertThat(headerAttributeKeys(attributes, "http.request.header."))
      .containsExactly("http.request.header.x-test-request")
    assertThat(headerAttributeKeys(attributes, "http.response.header.")).isEmpty()
  }

  private fun captureAttributes(configure: (KtorServerTelemetryBuilder) -> Unit): Attributes {
    configureHeaders = configure
    startServer()
    try {
      val request = AggregatedHttpRequest.of(
        RequestHeaders.builder(HttpMethod.GET, resolveAddress(endpoint))
          .add("X-Test-Request", "request-value")
          .add("Authorization", "secret-value")
          .build()
      )
      val response = client.execute(request).aggregate().join()
      assertThat(response.status().code()).isEqualTo(endpoint.status)

      testing.waitForTraces(1)
      return testing.spans().single().attributes
    } finally {
      cleanupServer()
    }
  }

  private fun headerAttributeKeys(attributes: Attributes, prefix: String): List<String> = attributes.asMap().keys.map { it.key }.filter { it.startsWith(prefix) }
}
