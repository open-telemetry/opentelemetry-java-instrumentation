/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ws.v2_0;

import static io.opentelemetry.instrumentation.testing.util.InstrumentationScopeAssertions.hasScopeName;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.CodeAttributes.CODE_FUNCTION_NAME;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import javax.xml.transform.Source;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.ws.context.DefaultMessageContext;
import org.springframework.ws.server.endpoint.annotation.Endpoint;
import org.springframework.ws.server.endpoint.annotation.PayloadRoot;
import org.springframework.ws.server.endpoint.annotation.ResponsePayload;
import org.springframework.ws.server.endpoint.mapping.PayloadRootAnnotationMethodEndpointMapping;
import org.springframework.ws.soap.saaj.SaajSoapMessageFactory;
import org.springframework.ws.soap.server.SoapMessageDispatcher;
import org.springframework.xml.transform.StringResult;
import org.springframework.xml.transform.StringSource;

@SuppressWarnings("deprecation") // using deprecated semconv
class SpringWsBaselineTest {

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void dispatchSoapRequest() throws Exception {
    GenericApplicationContext context = new GenericApplicationContext();
    try {
      context.registerBeanDefinition("endpoint", new RootBeanDefinition(BaselineEndpoint.class));
      context.registerBeanDefinition(
          "endpointMapping",
          new RootBeanDefinition(PayloadRootAnnotationMethodEndpointMapping.class));
      context.registerBeanDefinition(
          "dispatcher", new RootBeanDefinition(SoapMessageDispatcher.class));
      context.refresh();

      SaajSoapMessageFactory messageFactory = new SaajSoapMessageFactory();
      messageFactory.afterPropertiesSet();
      DefaultMessageContext messageContext = new DefaultMessageContext(messageFactory);
      Transformer transformer = TransformerFactory.newInstance().newTransformer();
      transformer.transform(
          new StringSource("<helloRequest xmlns=\"urn:test\"/>"),
          messageContext.getRequest().getPayloadResult());

      SoapMessageDispatcher dispatcher = context.getBean(SoapMessageDispatcher.class);
      testing.runWithSpan("parent", () -> dispatcher.receive(messageContext));

      StringResult response = new StringResult();
      transformer.transform(messageContext.getResponse().getPayloadSource(), response);
      assertThat(response.toString()).contains("Hello from Spring WS");
    } finally {
      context.close();
    }

    if (Boolean.getBoolean("otel.instrumentation.common.controller-telemetry.enabled")) {
      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactly(
              span -> span.hasNoParent().hasName("parent"),
              span ->
                  span.hasParent(trace.getSpan(0))
                      .hasName("BaselineEndpoint.hello")
                      .hasKind(SpanKind.INTERNAL)
                      .satisfies(hasScopeName("io.opentelemetry.spring-ws-2.0"))
                      .hasAttributesSatisfyingExactly(
                          equalTo(
                              CODE_FUNCTION_NAME, BaselineEndpoint.class.getName() + ".hello"))));
    } else {
      testing.waitAndAssertTraces(
          trace -> trace.hasSpansSatisfyingExactly(span -> span.hasNoParent().hasName("parent")));
    }
  }

  @Endpoint
  public static class BaselineEndpoint {

    @PayloadRoot(namespace = "urn:test", localPart = "helloRequest")
    @ResponsePayload
    public Source hello() {
      return new StringSource("<helloResponse>Hello from Spring WS</helloResponse>");
    }
  }
}
