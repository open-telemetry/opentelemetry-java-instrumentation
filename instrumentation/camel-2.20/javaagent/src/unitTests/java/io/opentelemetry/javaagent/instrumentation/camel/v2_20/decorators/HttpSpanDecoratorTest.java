/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.camel.v2_20.decorators;

import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD_ORIGINAL;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.javaagent.instrumentation.camel.v2_20.CamelDirection;
import io.opentelemetry.javaagent.instrumentation.camel.v2_20.SpanDecorator;
import java.lang.reflect.Constructor;
import java.net.URL;
import java.net.URLClassLoader;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.DefaultExchange;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class HttpSpanDecoratorTest {

  @ParameterizedTest
  @CsvSource({
    "http, /users/user, GET /users/user",
    "https, /users/user, GET /users/user",
    "http, /users/user/123, GET",
    "http, /users/user/, GET"
  })
  void restletRouteUsesExactConfiguredPath(String scheme, String path, String spanName) {
    String requestUrl = scheme + "://localhost:9090" + path;
    Endpoint endpoint = mock(Endpoint.class);
    when(endpoint.getEndpointUri())
        .thenReturn("restlet://" + scheme + "://localhost:9090/users/user?restletMethod=GET");
    Exchange exchange = new DefaultExchange(new DefaultCamelContext());
    exchange.getIn().setHeader(Exchange.HTTP_METHOD, "GET");
    exchange.getIn().setHeader(Exchange.HTTP_URI, requestUrl);

    SpanDecorator decorator = new DecoratorRegistry().forComponent("restlet");
    assertThat(decorator.getOperationName(exchange, endpoint, CamelDirection.INBOUND))
        .isEqualTo(spanName);

    AttributesBuilder attributes = Attributes.builder();
    decorator.pre(attributes, exchange, endpoint, CamelDirection.INBOUND);
    assertThat(attributes.build().get(URL_FULL)).isEqualTo(requestUrl);
  }

  @Test
  void skipsServletRouteWhenServletApiIsNotVisible() throws Exception {
    String requestType = "javax.servlet.http.HttpServletRequest";
    Endpoint endpoint = mock(Endpoint.class);
    when(endpoint.getEndpointUri()).thenReturn("servlet:/hello");
    Exchange exchange = new DefaultExchange(new DefaultCamelContext());
    exchange.getIn().setHeader(Exchange.HTTP_METHOD, "GET");
    exchange.getIn().setHeader(Exchange.HTTP_SERVLET_REQUEST, mock(Class.forName(requestType)));

    Class<?> decoratorClass = ServletSpanDecorator.class;
    String decoratorName = decoratorClass.getName();
    URL[] urls = {decoratorClass.getProtectionDomain().getCodeSource().getLocation()};
    try (URLClassLoader loader =
        new URLClassLoader(urls, decoratorClass.getClassLoader()) {
          @Override
          protected synchronized Class<?> loadClass(String name, boolean resolve)
              throws ClassNotFoundException {
            if (name.equals(requestType)) {
              throw new ClassNotFoundException(name);
            }
            if (name.equals(decoratorName) || name.startsWith(decoratorName + "$")) {
              Class<?> loaded = findLoadedClass(name);
              return loaded == null ? findClass(name) : loaded;
            }
            return super.loadClass(name, resolve);
          }
        }) {
      Constructor<? extends SpanDecorator> constructor =
          loader.loadClass(decoratorName).asSubclass(SpanDecorator.class).getDeclaredConstructor();
      constructor.setAccessible(true);
      SpanDecorator decorator = constructor.newInstance();
      assertThat(decorator.getOperationName(exchange, endpoint, CamelDirection.INBOUND))
          .isEqualTo("GET");
    }
  }

  @Test
  void omitsOriginalWhenMethodIsAlreadyOther() {
    Exchange exchange = new DefaultExchange(new DefaultCamelContext());
    exchange.getIn().setHeader(Exchange.HTTP_METHOD, "_OTHER");
    Endpoint endpoint = mock(Endpoint.class);
    when(endpoint.getEndpointUri()).thenReturn("http://example.com");
    AttributesBuilder attributes = Attributes.builder();

    new HttpSpanDecorator().pre(attributes, exchange, endpoint, CamelDirection.OUTBOUND);

    Attributes extracted = attributes.build();
    assertThat(extracted.get(HTTP_REQUEST_METHOD)).isEqualTo("_OTHER");
    assertThat(extracted.get(HTTP_REQUEST_METHOD_ORIGINAL)).isNull();
  }
}
