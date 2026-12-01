/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.reactornetty.v1_0;

import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.netty.channel.ChannelOption;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientTestOptions;
import io.opentelemetry.testing.internal.armeria.common.HttpHeaderNames;
import java.net.URI;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.OS;
import reactor.netty.http.client.HttpClient;

class ReactorNettyHttpClientTest extends AbstractReactorNettyHttpClientTest {

  @Test
  void instrumentsRequestsAfterNestedResponseFailure() {
    IllegalStateException failure =
        new IllegalStateException("connection publisher assembly failed");
    HttpClient failingClient =
        createHttpClient()
            .mapConnect(connection -> {
              throw failure;
            });
    AtomicReference<Throwable> nestedFailure = new AtomicReference<>();
    HttpClient client = createHttpClient();
    URI uri = resolveAddress("/success");

    // mapConnect runs synchronously while the response publisher is assembled.
    assertThat(
            client
                .mapConnect(connection -> {
                  nestedFailure.set(catchThrowable(() -> failingClient.get().response()));
                  return connection;
                })
                .get()
                .uri(uri)
                .response())
        .isNotNull();
    assertThat(nestedFailure.get()).isSameAs(failure);

    int status =
        client
            .get()
            .uri(uri)
            .responseSingle((response, content) -> content.thenReturn(response.status().code()))
            .block();
    assertThat(status).isEqualTo(200);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName("GET")
                    .hasKind(SpanKind.CLIENT)
                    .hasNoParent()
                    .satisfies(data ->
                        assertThat(data.getInstrumentationScopeInfo().getName())
                            .isEqualTo("io.opentelemetry.reactor-netty-1.0")),
            span ->
                span.hasName("test-http-server")
                    .hasKind(SpanKind.SERVER)
                    .hasParent(trace.getSpan(0))));
  }

  @Override
  protected HttpClient createHttpClient() {
    int connectionTimeoutMillis = (int) CONNECTION_TIMEOUT.toMillis();
    return HttpClient.create()
        .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, connectionTimeoutMillis)
        .resolver(getAddressResolverGroup())
        .headers(headers -> headers.set(HttpHeaderNames.USER_AGENT, USER_AGENT));
  }

  @Override
  protected void configure(HttpClientTestOptions.Builder optionsBuilder) {
    super.configure(optionsBuilder);

    if (OS.WINDOWS.isCurrentOs()) {
      // Disable remote connection tests on Windows due to reactor-netty creating extra spans
      optionsBuilder.setTestRemoteConnection(false);
    } else {
      // Only run single connection tests on Linux due to networking stack differences
      optionsBuilder.setSingleConnectionFactory((host, port) -> {
        HttpClient httpClient =
            HttpClient.newConnection()
                .host(host)
                .port(port)
                .headers(headers -> headers.set(HttpHeaderNames.USER_AGENT, USER_AGENT));

        return (path, headers) ->
            httpClient
                .headers(h -> headers.forEach(h::add))
                .get()
                .uri(path)
                .responseSingle((resp, content) -> {
                  // Make sure to consume content since that's when we close the span.
                  return content.map(unused -> resp);
                })
                .block()
                .status()
                .code();
      });
    }
  }

  @Override
  protected Set<AttributeKey<?>> getHttpAttributes(URI uri) {
    if (uri.toString().contains("/success")) {
      // the single connection test does not report net.peer.* attributes; it only reports the
      // net.peer.sock.* attributes
      Set<AttributeKey<?>> attributes =
          new HashSet<>(HttpClientTestOptions.DEFAULT_HTTP_ATTRIBUTES);
      attributes.remove(SERVER_ADDRESS);
      attributes.remove(SERVER_PORT);
      return attributes;
    }
    return super.getHttpAttributes(uri);
  }
}
