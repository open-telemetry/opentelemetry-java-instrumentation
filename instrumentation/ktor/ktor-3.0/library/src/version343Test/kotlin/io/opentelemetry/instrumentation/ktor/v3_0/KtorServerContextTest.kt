/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.ktor.v3_0

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.server.application.*
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.response.respondText
import io.ktor.server.routing.*
import io.opentelemetry.api.trace.Span
import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension
import io.opentelemetry.sdk.testing.assertj.TraceAssert
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.util.function.Consumer

class KtorServerContextTest {
  companion object {
    @JvmStatic
    @RegisterExtension
    private val testing = LibraryInstrumentationExtension.create()
  }

  @ParameterizedTest
  @CsvSource("false,false", "true,false", "false,true", "true,true")
  fun `requests retain their own context after suspension`(extraContext: Boolean, dispatcherHop: Boolean) = runBlocking {
    val tracer = testing.openTelemetry.getTracer("test")
    val requestIndices = 0 until 4
    val server = embeddedServer(Netty, configure = {
      connector { port = 0 }
      callGroupSize = 1
    }) {
      install(KtorServerTelemetry) { openTelemetry(testing.openTelemetry) }
      if (extraContext) {
        // Like CallId, another interceptor can continue the pipeline under an extra context element.
        intercept(ApplicationCallPipeline.Setup) {
          withContext(CoroutineName("request")) { proceed() }
        }
      }
      routing {
        get("/context") {
          val requestIndex = checkNotNull(call.request.queryParameters["index"])
          delay(5)
          if (dispatcherHop) withContext(Dispatchers.IO) { delay(5) }
          tracer.spanBuilder("handler $requestIndex").startSpan().end()
          call.respondText(Span.current().isRecording.toString())
        }
      }
    }.start(wait = false)
    val client = HttpClient(CIO)
    val responses = try {
      val serverPort = server.engine.resolvedConnectors().single().port
      requestIndices.map { requestIndex ->
        val parent = tracer.spanBuilder("parent $requestIndex").setNoParent().startSpan()
        try {
          val response = client.get("http://localhost:$serverPort/context?index=$requestIndex") {
            header("traceparent", "00-${parent.spanContext.traceId}-${parent.spanContext.spanId}-01")
          }
          assertThat(response.status.value).isEqualTo(200)
          response.bodyAsText()
        } finally {
          parent.end()
        }
      }
    } finally {
      client.close()
      server.stop(0, 1000)
    }

    assertThat(responses).containsExactly("true", "true", "true", "true")
    testing.waitAndAssertTraces(requestIndices.map { requestIndex ->
      Consumer<TraceAssert> { trace ->
        trace.hasSpansSatisfyingExactly(
          { span -> span.hasName("parent $requestIndex").hasNoParent() },
          { span ->
            span.hasName("GET /context")
              .hasKind(SpanKind.SERVER)
              .hasParent(trace.getSpan(0))
          },
          { span -> span.hasName("handler $requestIndex").hasParent(trace.getSpan(1)) }
        )
      }
    })
  }
}
