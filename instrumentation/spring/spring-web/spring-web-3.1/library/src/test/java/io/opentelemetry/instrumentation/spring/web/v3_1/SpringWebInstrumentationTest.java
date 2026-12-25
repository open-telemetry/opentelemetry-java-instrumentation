/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.web.v3_1;

import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PROTOCOL_VERSION;
import static java.util.Collections.singletonList;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpClientTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientResult;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientTestOptions;
import java.net.URI;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

@SuppressWarnings("removal") // RestTemplate is deprecated for removal
class SpringWebInstrumentationTest extends AbstractHttpClientTest<HttpEntity<String>> {

  @RegisterExtension
  static final InstrumentationExtension testing = HttpClientInstrumentationExtension.forLibrary();

  static RestTemplate restTemplate;
  static RestTemplate readTimeoutRestTemplate;

  @BeforeAll
  static void setup() {
    restTemplate = createRestTemplate(false);
    readTimeoutRestTemplate = createRestTemplate(true);
  }

  @SuppressWarnings("PreferJavaTimeOverload")
  private static RestTemplate createRestTemplate(boolean withReadTimeout) {
    SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
    requestFactory.setConnectTimeout((int) CONNECTION_TIMEOUT.toMillis());
    if (withReadTimeout) {
      requestFactory.setReadTimeout((int) READ_TIMEOUT.toMillis());
    }
    RestTemplate template = new RestTemplate(requestFactory);
    template
        .getInterceptors()
        .add(
            SpringWebTelemetry.builder(testing.getOpenTelemetry())
                .setRequestHeaders(AbstractHttpClientTest.TEST_HEADERS)
                .setResponseHeaders(AbstractHttpClientTest.TEST_HEADERS)
                .build()
                .createInterceptor());
    return template;
  }

  @Override
  public HttpEntity<String> buildRequest(String method, URI uri, Map<String, String> headers) {
    HttpHeaders httpHeaders = new HttpHeaders();
    headers.forEach((k, v) -> httpHeaders.put(k, singletonList(v)));
    return new HttpEntity<>(httpHeaders);
  }

  @Override
  public int sendRequest(
      HttpEntity<String> request, String method, URI uri, Map<String, String> headers)
      throws Exception {
    try {
      RestTemplate client = readTimeoutCheck(uri) ? readTimeoutRestTemplate : restTemplate;
      return client
          .exchange(uri, HttpMethod.valueOf(method), request, String.class)
          .getStatusCode()
          .value();
    } catch (ResourceAccessException e) {
      throw (Exception) e.getCause();
    }
  }

  @Override
  public void sendRequestWithCallback(
      HttpEntity<String> request,
      String method,
      URI uri,
      Map<String, String> headers,
      HttpClientResult httpClientResult) {
    try {
      RestTemplate client = readTimeoutCheck(uri) ? readTimeoutRestTemplate : restTemplate;
      client.execute(
          uri,
          HttpMethod.valueOf(method),
          req -> headers.forEach(req.getHeaders()::add),
          response -> {
            httpClientResult.complete(response.getStatusCode().value());
            return null;
          });
    } catch (ResourceAccessException e) {
      httpClientResult.complete(e.getCause());
    }
  }

  private static boolean readTimeoutCheck(URI uri) {
    boolean isReadTimeout = "/read-timeout".equals(uri.getPath());
    return isReadTimeout;
  }

  @Override
  protected void configure(HttpClientTestOptions.Builder optionsBuilder) {
    optionsBuilder.setExpectResponseCodeOnRedirectError(false);
    optionsBuilder.setMaxRedirects(20);
    optionsBuilder.disableTestNonStandardHttpMethod();

    optionsBuilder.setHttpAttributes(uri -> {
      Set<AttributeKey<?>> attributes =
          new HashSet<>(HttpClientTestOptions.DEFAULT_HTTP_ATTRIBUTES);
      attributes.remove(NETWORK_PROTOCOL_VERSION);
      return attributes;
    });
  }
}
