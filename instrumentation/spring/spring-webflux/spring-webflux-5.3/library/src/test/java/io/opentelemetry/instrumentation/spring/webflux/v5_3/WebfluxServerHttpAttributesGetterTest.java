/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webflux.v5_3;

import static java.util.logging.Level.FINE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.web.reactive.HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE;

import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.util.pattern.PathPatternParser;

class WebfluxServerHttpAttributesGetterTest {

  @Test
  void readsStatusCodeWithoutLoggingFailure() {
    MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/"));
    WebfluxServerHttpAttributesGetter getter = new WebfluxServerHttpAttributesGetter();
    Logger logger = Logger.getLogger(WebfluxServerHttpAttributesGetter.class.getName());
    Level previousLevel = logger.getLevel();
    Handler handler = mock(Handler.class);
    logger.addHandler(handler);
    logger.setLevel(FINE);
    try {
      assertThat(getter.getHttpResponseStatusCode(exchange, exchange, null)).isNull();
      exchange.getResponse().setStatusCode(HttpStatus.ACCEPTED);
      assertThat(getter.getHttpResponseStatusCode(exchange, exchange, null)).isEqualTo(202);
      verifyNoInteractions(handler);
    } finally {
      logger.removeHandler(handler);
      logger.setLevel(previousLevel);
    }
  }

  @Test
  void routeLookup() {
    MockServerWebExchange exchange =
        MockServerWebExchange.from(MockServerHttpRequest.get("/app/items/123").contextPath("/app"));
    WebfluxServerHttpAttributesGetter getter = new WebfluxServerHttpAttributesGetter();

    assertThat(getter.getHttpRoute(exchange)).isNull();
    assertThat(WebfluxServerHttpAttributesGetter.getRoute(exchange)).isNull();

    exchange.getAttributes().put(BEST_MATCHING_PATTERN_ATTRIBUTE, "/**");
    assertThat(getter.getHttpRoute(exchange)).isNull();
    assertThat(WebfluxServerHttpAttributesGetter.getRoute(exchange)).isNull();

    exchange.getAttributes().put(BEST_MATCHING_PATTERN_ATTRIBUTE, "items/{id}");
    assertThat(getter.getHttpRoute(exchange)).isEqualTo("/app/items/{id}");
    assertThat(WebfluxServerHttpAttributesGetter.getRoute(exchange)).isEqualTo("/app/items/{id}");

    exchange
        .getAttributes()
        .put(BEST_MATCHING_PATTERN_ATTRIBUTE, new PathPatternParser().parse("/items/{id}"));
    assertThat(getter.getHttpRoute(exchange)).isEqualTo("/app/items/{id}");
    assertThat(WebfluxServerHttpAttributesGetter.getRoute(exchange)).isEqualTo("/app/items/{id}");
  }
}
