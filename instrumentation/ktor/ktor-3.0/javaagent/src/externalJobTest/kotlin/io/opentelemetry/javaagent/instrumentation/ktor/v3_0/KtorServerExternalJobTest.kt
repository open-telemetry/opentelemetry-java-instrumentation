/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.ktor.v3_0

import io.ktor.server.application.*
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respondText
import io.ktor.server.routing.*
import io.opentelemetry.api.trace.Span
import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension
import io.opentelemetry.sdk.testing.assertj.TraceAssert
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.Executors
import java.util.function.Consumer

class KtorServerExternalJobTest {
  companion object {
    @JvmStatic
    @RegisterExtension
    private val testing = AgentInstrumentationExtension.create()
  }

  @Test
  fun `requests retain their own context after awaiting an external job`() {
    val tracer = testing.openTelemetry.getTracer("test")
    val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    val externalScope = CoroutineScope(dispatcher)
    // Create these jobs outside any request context, as in the regression from #18373.
    val jobs = List(4) {
      externalScope.launch(start = CoroutineStart.LAZY) { delay(50) }
    }
    // CIO avoids a Netty server span masking a loss of the Ktor request context.
    val server = embeddedServer(CIO, port = 0) {
      // The Java agent installs the instrumentation. Do not install KtorServerTelemetry here.
      routing {
        get("/external-job") {
          val requestIndex = checkNotNull(call.request.queryParameters["index"]).toInt()
          tracer.spanBuilder("before join $requestIndex").startSpan().end()
          jobs[requestIndex].join()
          tracer.spanBuilder("after join $requestIndex").startSpan().end()
          val recording = Span.current().isRecording
          externalScope.async { tracer.spanBuilder("async $requestIndex").startSpan().end() }.await()
          call.respondText(recording.toString())
        }
      }
    }
    val responses = try {
      server.start(wait = false)
      val serverPort = runBlocking { server.engine.resolvedConnectors().single().port }
      jobs.indices.map { requestIndex ->
        val parent = tracer.spanBuilder("parent $requestIndex").setNoParent().startSpan()
        val uri = URI("http://localhost:$serverPort/external-job?index=$requestIndex")
        val connection = uri.toURL().openConnection() as HttpURLConnection
        try {
          connection.connectTimeout = 10000
          connection.readTimeout = 10000
          connection.setRequestProperty("traceparent", "00-${parent.spanContext.traceId}-${parent.spanContext.spanId}-01")
          assertThat(connection.responseCode).isEqualTo(200)
          connection.inputStream.bufferedReader().use { reader -> reader.readText() }
        } finally {
          connection.disconnect()
          parent.end()
        }
      }
    } finally {
      server.stop(0, 1000)
      externalScope.cancel()
      dispatcher.close()
    }

    assertThat(responses).containsExactly("true", "true", "true", "true")
    testing.waitAndAssertTraces(jobs.indices.map { requestIndex ->
      Consumer<TraceAssert> { trace ->
        trace.hasSpansSatisfyingExactly(
          { span -> span.hasName("parent $requestIndex").hasNoParent() },
          { span ->
            span.hasName("GET /external-job")
              .hasKind(SpanKind.SERVER)
              .hasParent(trace.getSpan(0))
          },
          { span -> span.hasName("before join $requestIndex").hasParent(trace.getSpan(1)) },
          { span -> span.hasName("after join $requestIndex").hasParent(trace.getSpan(1)) },
          { span -> span.hasName("async $requestIndex").hasParent(trace.getSpan(1)) }
        )
      }
    })
  }
}
