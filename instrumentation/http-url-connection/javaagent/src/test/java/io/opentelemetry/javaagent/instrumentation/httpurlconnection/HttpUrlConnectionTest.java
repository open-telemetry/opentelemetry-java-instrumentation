/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.httpurlconnection;

import static io.opentelemetry.api.common.AttributeKey.stringArrayKey;
import static io.opentelemetry.api.trace.SpanKind.CLIENT;
import static io.opentelemetry.api.trace.SpanKind.INTERNAL;
import static io.opentelemetry.api.trace.SpanKind.SERVER;
import static io.opentelemetry.instrumentation.testing.util.TestServerServiceMapping.expectedMappedServiceName;
import static io.opentelemetry.javaagent.instrumentation.httpurlconnection.StreamUtils.readLines;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.ExceptionAttributes.EXCEPTION_TYPE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PROTOCOL_VERSION;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;
import static io.opentelemetry.semconv.incubating.ServerIncubatingAttributes.SERVER_SERVICE_NAME;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.instrumentation.test.utils.PortUtils;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpClientTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientTestOptions;
import io.opentelemetry.sdk.testing.assertj.AttributeAssertion;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpRetryException;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ProtocolException;
import java.net.Proxy;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.FutureTask;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowingConsumer;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

@SuppressWarnings("deprecation") // using deprecated semconv
class HttpUrlConnectionTest extends AbstractHttpClientTest<HttpURLConnection> {

  @RegisterExtension
  static final InstrumentationExtension testing = HttpClientInstrumentationExtension.forAgent();

  static final List<String> RESPONSE = singletonList("Hello.");
  static final int STATUS = 200;

  @Override
  public HttpURLConnection buildRequest(String method, URI uri, Map<String, String> headers)
      throws Exception {
    return (HttpURLConnection) uri.toURL().openConnection();
  }

  @Override
  public int sendRequest(
      HttpURLConnection connection, String method, URI uri, Map<String, String> headers)
      throws Exception {
    if (uri.getPath().endsWith("/read-timeout")) {
      connection.setReadTimeout((int) READ_TIMEOUT.toMillis());
    }
    try {
      connection.setRequestMethod(method);
      headers.forEach(connection::setRequestProperty);
      connection.setRequestProperty("Connection", "close");
      connection.setUseCaches(true);
      connection.setConnectTimeout((int) CONNECTION_TIMEOUT.toMillis());
      Span parentSpan = Span.current();
      try (InputStream stream = connection.getInputStream()) {
        assertThat(Span.current()).isEqualTo(parentSpan);
      }
      return connection.getResponseCode();
    } finally {
      connection.disconnect();
    }
  }

  @Override
  protected void configure(HttpClientTestOptions.Builder optionsBuilder) {
    optionsBuilder.setMaxRedirects(20);

    // HttpURLConnection can't be reused
    optionsBuilder.disableTestReusedRequest();
    optionsBuilder.disableTestCallback();
    optionsBuilder.disableTestNonStandardHttpMethod();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void traceRequest(boolean useCache) throws IOException {
    URL url = resolveAddress("/success").toURL();

    testing.runWithSpan(
        "someTrace",
        () -> {
          HttpURLConnection connection = (HttpURLConnection) url.openConnection();
          connection.setUseCaches(useCache);
          assertThat(Span.current().getSpanContext().isValid()).isTrue();
          List<String> lines;
          try (InputStream stream = connection.getInputStream()) {
            lines = readLines(stream);
          }
          assertThat(connection.getResponseCode()).isEqualTo(STATUS);
          assertThat(lines).isEqualTo(RESPONSE);

          // call again to ensure the cycling is ok
          connection = (HttpURLConnection) url.openConnection();
          connection.setUseCaches(useCache);
          assertThat(Span.current().getSpanContext().isValid()).isTrue();
          // call before input stream to test alternate behavior
          assertThat(connection.getResponseCode()).isEqualTo(STATUS);
          connection.getInputStream();
          // one more to ensure state is working
          try (InputStream stream = connection.getInputStream()) {
            lines = readLines(stream);
          }
          assertThat(lines).isEqualTo(RESPONSE);
        });

    List<AttributeAssertion> attributes =
        new ArrayList<>(
            asList(
                equalTo(NETWORK_PROTOCOL_VERSION, "1.1"),
                equalTo(SERVER_ADDRESS, "localhost"),
                equalTo(SERVER_PORT, url.getPort()),
                equalTo(URL_FULL, url.toString()),
                equalTo(HTTP_REQUEST_METHOD, "GET"),
                equalTo(HTTP_RESPONSE_STATUS_CODE, STATUS),
                equalTo(SERVER_SERVICE_NAME, expectedMappedServiceName())));

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("someTrace").hasNoParent(),
            span ->
                span.hasName("GET")
                    .hasKind(CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(attributes),
            span -> span.hasName("test-http-server").hasKind(SERVER).hasParent(trace.getSpan(1)),
            span ->
                span.hasName("GET")
                    .hasKind(CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(attributes),
            span -> span.hasName("test-http-server").hasKind(SERVER).hasParent(trace.getSpan(3))));
  }

  @RepeatedTest(10)
  void testBrokenApiUsage() throws IOException {
    URL url = resolveAddress("/success").toURL();
    HttpURLConnection connection =
        testing.runWithSpan(
            "someTrace",
            () -> {
              HttpURLConnection con = (HttpURLConnection) url.openConnection();
              con.setRequestProperty("Connection", "close");
              assertThat(Span.current().getSpanContext().isValid()).isTrue();
              assertThat(con.getResponseCode()).isEqualTo(STATUS);
              return con;
            });

    List<AttributeAssertion> attributes =
        new ArrayList<>(
            asList(
                equalTo(NETWORK_PROTOCOL_VERSION, "1.1"),
                equalTo(SERVER_ADDRESS, "localhost"),
                equalTo(SERVER_PORT, url.getPort()),
                equalTo(URL_FULL, url.toString()),
                equalTo(HTTP_REQUEST_METHOD, "GET"),
                equalTo(HTTP_RESPONSE_STATUS_CODE, STATUS),
                equalTo(SERVER_SERVICE_NAME, expectedMappedServiceName())));

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("someTrace").hasNoParent(),
            span ->
                span.hasName("GET")
                    .hasKind(CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(attributes),
            span -> span.hasName("test-http-server").hasKind(SERVER).hasParent(trace.getSpan(1))));

    connection.disconnect();
  }

  @Test
  void testPostRequest() throws IOException {
    URL url = resolveAddress("/success").toURL();
    testing.runWithSpan(
        "someTrace",
        () -> {
          HttpURLConnection connection = (HttpURLConnection) url.openConnection();
          connection.setRequestMethod("POST");

          String urlParameters = "q=ASDF&w=&e=&r=12345&t=";

          // Send post request
          connection.setDoOutput(true);
          try (DataOutputStream outputStream = new DataOutputStream(connection.getOutputStream())) {
            outputStream.writeBytes(urlParameters);
            outputStream.flush();
          }

          assertThat(connection.getResponseCode()).isEqualTo(STATUS);

          List<String> lines;
          try (InputStream stream = connection.getInputStream()) {
            lines = readLines(stream);
          }
          assertThat(lines).isEqualTo(RESPONSE);
        });

    List<AttributeAssertion> attributes =
        new ArrayList<>(
            asList(
                equalTo(NETWORK_PROTOCOL_VERSION, "1.1"),
                equalTo(SERVER_ADDRESS, "localhost"),
                equalTo(SERVER_PORT, url.getPort()),
                equalTo(URL_FULL, url.toString()),
                equalTo(HTTP_REQUEST_METHOD, "POST"),
                equalTo(HTTP_RESPONSE_STATUS_CODE, STATUS),
                equalTo(SERVER_SERVICE_NAME, expectedMappedServiceName())));

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("someTrace").hasNoParent(),
            span ->
                span.hasName("POST")
                    .hasKind(CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(attributes),
            span -> span.hasName("test-http-server").hasKind(SERVER).hasParent(trace.getSpan(1))));
  }

  @Test
  void getOutputStreamShouldTransformGetIntoPost() throws IOException {
    URL url = resolveAddress("/success").toURL();
    testing.runWithSpan(
        "someTrace",
        () -> {
          HttpURLConnection connection = (HttpURLConnection) url.openConnection();

          assertThat(connection.getClass().getName())
              .isEqualTo("sun.net.www.protocol.http.HttpURLConnection");

          connection.setRequestMethod("GET");

          String urlParameters = "q=ASDF&w=&e=&r=12345&t=";

          // Send POST request
          connection.setDoOutput(true);
          try (DataOutputStream outputStream = new DataOutputStream(connection.getOutputStream())) {
            outputStream.writeBytes(urlParameters);
            outputStream.flush();
          }

          assertThat(connection.getResponseCode()).isEqualTo(STATUS);

          List<String> lines;
          try (InputStream stream = connection.getInputStream()) {
            lines = readLines(stream);
          }
          assertThat(lines).isEqualTo(RESPONSE);
        });

    List<AttributeAssertion> attributes =
        new ArrayList<>(
            asList(
                equalTo(NETWORK_PROTOCOL_VERSION, "1.1"),
                equalTo(SERVER_ADDRESS, "localhost"),
                equalTo(SERVER_PORT, url.getPort()),
                equalTo(URL_FULL, url.toString()),
                equalTo(HTTP_REQUEST_METHOD, "POST"),
                equalTo(HTTP_RESPONSE_STATUS_CODE, STATUS),
                equalTo(SERVER_SERVICE_NAME, expectedMappedServiceName())));

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("someTrace").hasNoParent(),
            span ->
                span.hasName("POST")
                    .hasKind(CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(attributes),
            span -> span.hasName("test-http-server").hasKind(SERVER).hasParent(trace.getSpan(1))));
  }

  private static Stream<Arguments> errorResponseCases() {
    return Stream.of(
        argumentSet("ordinary error response", false, true),
        argumentSet("upload rejected by getOutputStream", true, false),
        argumentSet("upload rejected by getInputStream", true, true));
  }

  @ParameterizedTest
  @MethodSource("errorResponseCases")
  void captureResponseHeadersWithoutRestartingRequest(boolean expectContinue, boolean readResponse)
      throws Exception {
    String method = expectContinue ? "POST" : "GET";
    URL url =
        sendRequestAndCheckNoReplay(
            "HTTP/1.1 417 Expectation Failed\r\n",
            connection -> {
              if (expectContinue) {
                connection.setRequestMethod(method);
                connection.setRequestProperty("Expect", "100-continue");
                connection.setDoOutput(true);
                connection.setChunkedStreamingMode(0);
              }
              assertThatThrownBy(
                      readResponse ? connection::getInputStream : connection::getOutputStream)
                  .isInstanceOf(expectContinue ? ProtocolException.class : IOException.class);
            });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName(method)
                .hasKind(CLIENT)
                .hasStatus(StatusData.error())
                .hasEventsSatisfyingExactly()
                .hasAttributesSatisfyingExactly(
                    equalTo(HTTP_RESPONSE_STATUS_CODE, 417),
                    equalTo(ERROR_TYPE, "417"),
                    equalTo(HTTP_REQUEST_METHOD, method),
                    equalTo(URL_FULL, url.toString()),
                    equalTo(NETWORK_PROTOCOL_VERSION, "1.1"),
                    equalTo(SERVER_ADDRESS, url.getHost()),
                    equalTo(SERVER_PORT, url.getPort()),
                    equalTo(
                        SERVER_SERVICE_NAME,
                        url.getHost().equals("127.0.0.1") ? expectedMappedServiceName() : null),
                    equalTo(
                        stringArrayKey("http.response.header.x-test-response"),
                        expectContinue ? null : singletonList("test")))));
  }

  @ParameterizedTest
  @CsvSource({
    "302, Found, Location: /redirect",
    "401, Unauthorized, WWW-Authenticate: Basic realm=\"test\"",
    "407, Proxy Authentication Required, Proxy-Authenticate: Basic realm=\"test\""
  })
  void captureResponseHeadersFromStreamingRetry(
      int statusCode, String reason, String responseHeader) throws Exception {
    URL url =
        sendRequestAndCheckNoReplay(
            "HTTP/1.1 " + statusCode + " " + reason + "\r\n" + responseHeader + "\r\n",
            connection -> {
              connection.setRequestMethod("POST");
              connection.setDoOutput(true);
              connection.setFixedLengthStreamingMode(0);
              connection.setInstanceFollowRedirects(true);
              connection.getOutputStream().close();

              assertThatThrownBy(connection::getInputStream).isInstanceOf(HttpRetryException.class);
            });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("POST")
                .hasKind(CLIENT)
                .hasStatus(StatusData.error())
                .hasAttributesSatisfyingExactly(
                    equalTo(HTTP_RESPONSE_STATUS_CODE, statusCode),
                    equalTo(
                        ERROR_TYPE,
                        statusCode == 302
                            ? HttpRetryException.class.getName()
                            : Integer.toString(statusCode)),
                    equalTo(HTTP_REQUEST_METHOD, "POST"),
                    equalTo(URL_FULL, url.toString()),
                    equalTo(NETWORK_PROTOCOL_VERSION, "1.1"),
                    equalTo(SERVER_ADDRESS, url.getHost()),
                    equalTo(SERVER_PORT, url.getPort()),
                    equalTo(
                        SERVER_SERVICE_NAME,
                        url.getHost().equals("127.0.0.1") ? expectedMappedServiceName() : null),
                    equalTo(
                        stringArrayKey("http.response.header.x-test-response"),
                        singletonList("test")))
                .hasEventsSatisfyingExactly(event ->
                    event
                        .hasName("exception")
                        .hasAttributesSatisfying(
                            asList(equalTo(EXCEPTION_TYPE, HttpRetryException.class.getName()))))));
  }

  private static URL sendRequestAndCheckNoReplay(
      String responseHead, ThrowingConsumer<HttpURLConnection> request) throws Exception {
    try (ServerSocketChannel server = ServerSocketChannel.open()) {
      InetAddress loopback = InetAddress.getLoopbackAddress();
      server.bind(new InetSocketAddress(loopback, 0));
      server.socket().setSoTimeout((int) CONNECTION_TIMEOUT.toMillis());
      FutureTask<Void> respond =
          new FutureTask<>(() -> {
            try (Socket socket = server.socket().accept()) {
              socket.setSoTimeout((int) READ_TIMEOUT.toMillis());
              BufferedReader headers =
                  new BufferedReader(new InputStreamReader(socket.getInputStream(), US_ASCII));
              for (String line; (line = headers.readLine()) != null && !line.isEmpty(); ) {
                // Read the request headers before sending a final response.
              }
              String response =
                  responseHead
                      + "Content-Length: 0\r\n"
                      + "X-Test-Response: test\r\n"
                      + "Connection: close\r\n\r\n";
              socket.getOutputStream().write(response.getBytes(US_ASCII));
            }
            return null;
          });
      new Thread(respond, "http-url-connection-test-server").start();

      URL url =
          new URI(
                  "http",
                  null,
                  loopback.getHostAddress(),
                  server.socket().getLocalPort(),
                  "/",
                  null,
                  null)
              .toURL();
      HttpURLConnection connection = (HttpURLConnection) url.openConnection(Proxy.NO_PROXY);
      try {
        connection.setConnectTimeout((int) CONNECTION_TIMEOUT.toMillis());
        connection.setReadTimeout((int) READ_TIMEOUT.toMillis());
        request.accept(connection);
      } finally {
        connection.disconnect();
      }
      respond.get(10, SECONDS);

      // Any retry triggered by span completion would already have connected by now.
      server.configureBlocking(false);
      try (SocketChannel unexpected = server.accept()) {
        assertThat(unexpected).isNull();
      }
      return url;
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"http", "https"})
  void traceRequestWithConnectionFailure(String scheme) {
    String uri = scheme + "://localhost:" + PortUtils.UNUSABLE_PORT;

    Throwable thrown =
        catchThrowable(() ->
            testing.runWithSpan(
                "someTrace",
                () -> {
                  URL url = new URI(uri).toURL();
                  URLConnection connection = url.openConnection();
                  connection.setConnectTimeout(10000);
                  connection.setReadTimeout(10000);
                  assertThat(Span.current().getSpanContext().isValid()).isTrue();
                  connection.getInputStream();
                }));

    List<AttributeAssertion> attributes =
        new ArrayList<>(
            asList(
                equalTo(NETWORK_PROTOCOL_VERSION, "1.1"),
                equalTo(SERVER_ADDRESS, "localhost"),
                equalTo(SERVER_PORT, PortUtils.UNUSABLE_PORT),
                equalTo(URL_FULL, uri),
                equalTo(HTTP_REQUEST_METHOD, "GET"),
                equalTo(ERROR_TYPE, "java.net.ConnectException"),
                equalTo(SERVER_SERVICE_NAME, expectedMappedServiceName())));

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName("someTrace")
                    .hasKind(INTERNAL)
                    .hasNoParent()
                    .hasStatus(StatusData.error())
                    .hasException(thrown),
            span ->
                span.hasName("GET")
                    .hasKind(CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.error())
                    .hasException(thrown)
                    .hasAttributesSatisfyingExactly(attributes)));
  }
}
