/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.pekkohttp.v1_0

import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension
import io.opentelemetry.instrumentation.testing.junit.http.{
  HttpServerInstrumentationExtension,
  HttpServerTestOptions,
  ServerEndpoint
}
import io.opentelemetry.sdk.testing.assertj.{
  OpenTelemetryAssertions,
  SpanDataAssert,
  TraceAssert
}
import io.opentelemetry.sdk.trace.data.{SpanData, StatusData}
import io.opentelemetry.semconv.HttpAttributes
import io.opentelemetry.semconv.NetworkAttributes.NETWORK_PROTOCOL_VERSION
import io.opentelemetry.testing.internal.armeria.client.{
  ClientFactory,
  WebClient
}
import io.opentelemetry.testing.internal.armeria.common.{
  AggregatedHttpRequest,
  HttpMethod,
  RequestHeaders
}
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

import java.util.Collections
import java.util.function.Consumer
import scala.util.Try

class PekkoHttpServerInstrumentationTestHttp2
    extends AbstractHttpServerInstrumentationTest {

  @RegisterExtension val extension: InstrumentationExtension =
    HttpServerInstrumentationExtension.forAgent()

  override protected def setupServer(): AnyRef = {
    PekkoHttpTestHttp2WebServer.start(port)
    // returning the server makes the inherited teardown call stopServer
    PekkoHttpTestHttp2WebServer
  }

  override protected def stopServer(server: Object): Unit =
    PekkoHttpTestHttp2WebServer.stop()

  override protected def protocolPrefix: String = "h2c://"

  override protected def configure(
      options: HttpServerTestOptions
  ): Unit = {
    super.configure(options)
    options.setTestHttpPipelining(false)
    options.useHttp2()
    // pekko-http tears down the http/2 connection when the handler future fails instead of
    // responding with 500, see testException for the span that is produced
    options.setTestException(false)
  }

  @Test def testException(): Unit = {
    val request = AggregatedHttpRequest.of(
      HttpMethod.GET,
      resolveAddress(ServerEndpoint.EXCEPTION, protocolPrefix)
    )
    // the connection is torn down without a response, we only care about the emitted span
    Try(client.execute(request).aggregate.join)

    testing.waitAndAssertTraces(new Consumer[TraceAssert] {
      override def accept(trace: TraceAssert): Unit = {
        trace.anySatisfy(new Consumer[SpanData] {
          override def accept(span: SpanData): Unit =
            OpenTelemetryAssertions
              .assertThat(span)
              .hasKind(SpanKind.SERVER)
              .hasStatus(StatusData.error())
              .hasException(
                new IllegalStateException(ServerEndpoint.EXCEPTION.getBody)
              )
        })
      }
    })
  }

  // an http/2 enabled binding serves http/1.1 connections as well, those requests are traced by
  // PekkoHttpServerTracer and the handler wrapper only makes the context available to user code
  @Test def testHttp1Request(): Unit = {
    val request = AggregatedHttpRequest.of(
      HttpMethod.GET,
      resolveAddress(ServerEndpoint.SUCCESS, "h1c://")
    )
    val response = client.execute(request).aggregate.join
    assertThat(response.status.code).isEqualTo(ServerEndpoint.SUCCESS.getStatus)

    testing.waitAndAssertTraces(new Consumer[TraceAssert] {
      override def accept(trace: TraceAssert): Unit = {
        trace.hasSpansSatisfyingExactly(
          serverSpan("1.1"),
          controllerSpan(trace)
        )
        ()
      }
    })
  }

  // the client negotiates an upgrade from http/1.1 to h2c rather than using the http/2 preface.
  // pekko replays the request that was upgraded with through the http/2 stack, so it arrives with
  // the attribute that PekkoHttpServerTracer attached to it while it was still an http/1.1
  // request, and has to be given a span of its own
  @Test def testHttp2Upgrade(): Unit = {
    val factory = ClientFactory.builder().useHttp2Preface(false).build()
    val response =
      try {
        // an h2c uri would make armeria use the preface, http lets it negotiate
        WebClient
          .builder(s"http://localhost:$port")
          .factory(factory)
          .build()
          .get("/" + ServerEndpoint.SUCCESS.rawPath())
          .aggregate()
          .join()
      } finally {
        // close the connection before asserting so that any span that pekko-http ends when the
        // connection is closed is exported before the assertions run
        factory.close()
      }
    assertThat(response.status.code).isEqualTo(ServerEndpoint.SUCCESS.getStatus)

    testing.waitAndAssertTraces(
      // the http/1.1 exchange that carried the upgrade, answered with 101 Switching Protocols
      new Consumer[TraceAssert] {
        override def accept(trace: TraceAssert): Unit = {
          trace.hasSpansSatisfyingExactly(upgradeSpan(101))
          ()
        }
      },
      // the upgraded request, replayed through the http/2 stack, gets a span of its own rather
      // than reusing the one that was ended with the 101 response
      new Consumer[TraceAssert] {
        override def accept(trace: TraceAssert): Unit = {
          trace.hasSpansSatisfyingExactly(upgradeSpan(404))
          ()
        }
      },
      // the request that the test sent, over the upgraded connection
      new Consumer[TraceAssert] {
        override def accept(trace: TraceAssert): Unit = {
          trace.hasSpansSatisfyingExactly(
            serverSpan("2"),
            controllerSpan(trace)
          )
          ()
        }
      }
    )
  }

  // pekko-http 2.x answers a request that fails http/2 request parsing with 400 itself, on the same
  // connection, without passing it to the handler, a request that follows on that connection is
  // traced as usual
  @Test def testHttp2ParsingError(): Unit = {
    assumeTrue(PekkoHttpTestBinding.ANSWERS_HTTP2_PARSING_ERRORS)

    // more headers than the default pekko.http.server.parsing.max-header-count of 64
    val headers = RequestHeaders
      .builder(
        HttpMethod.GET,
        resolveAddress(ServerEndpoint.SUCCESS, protocolPrefix)
      )
    (1 to 100).foreach(i => headers.add(s"x-header-$i", "value"))
    val badResponse = client
      .execute(AggregatedHttpRequest.of(headers.build()))
      .aggregate
      .join
    assertThat(badResponse.status.code).isEqualTo(400)

    val response = client
      .execute(
        AggregatedHttpRequest.of(
          HttpMethod.GET,
          resolveAddress(ServerEndpoint.SUCCESS, protocolPrefix)
        )
      )
      .aggregate
      .join
    assertThat(response.status.code).isEqualTo(ServerEndpoint.SUCCESS.getStatus)

    testing.waitAndAssertTraces(new Consumer[TraceAssert] {
      override def accept(trace: TraceAssert): Unit = {
        trace.hasSpansSatisfyingExactly(
          serverSpan("2"),
          controllerSpan(trace)
        )
        ()
      }
    })
  }

  // concurrent requests on one http/2 connection whose responses the application completes on its
  // own executor, with the context of the request current, each request is traced on its own,
  // without inheriting the context of another request of the connection
  @Test def testResponsesCompletedOnSeparateExecutor(): Unit = {
    val count = 20
    val responses = (1 to count).map(_ =>
      client
        .execute(
          AggregatedHttpRequest.of(
            HttpMethod.GET,
            resolveAddress(
              PekkoHttpTestHttp2WebServer.SEPARATE_EXECUTOR,
              protocolPrefix
            )
          )
        )
        .aggregate
    )
    responses.foreach(response =>
      assertThat(response.join.status.code)
        .isEqualTo(PekkoHttpTestHttp2WebServer.SEPARATE_EXECUTOR.getStatus)
    )

    testing.waitAndAssertTraces(
      Collections.nCopies(
        count,
        new Consumer[TraceAssert] {
          override def accept(trace: TraceAssert): Unit = {
            trace.hasSpansSatisfyingExactly(
              serverSpan("2"),
              controllerSpan(trace)
            )
            ()
          }
        }
      )
    )
  }

  private def upgradeSpan(status: Long): Consumer[SpanDataAssert] =
    new Consumer[SpanDataAssert] {
      override def accept(span: SpanDataAssert): Unit = {
        span
          .hasKind(SpanKind.SERVER)
          .hasNoParent()
          .hasAttribute(
            HttpAttributes.HTTP_RESPONSE_STATUS_CODE,
            java.lang.Long.valueOf(status)
          )
        ()
      }
    }

  private def serverSpan(protocolVersion: String): Consumer[SpanDataAssert] =
    new Consumer[SpanDataAssert] {
      override def accept(span: SpanDataAssert): Unit = {
        span
          .hasName("GET")
          .hasKind(SpanKind.SERVER)
          .hasNoParent()
          .hasAttribute(NETWORK_PROTOCOL_VERSION, protocolVersion)
        ()
      }
    }

  private def controllerSpan(trace: TraceAssert): Consumer[SpanDataAssert] =
    new Consumer[SpanDataAssert] {
      override def accept(span: SpanDataAssert): Unit = {
        span
          .hasName("controller")
          .hasKind(SpanKind.INTERNAL)
          .hasParent(trace.getSpan(0))
        ()
      }
    }
}
