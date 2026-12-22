/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webmvc.v5_3;

import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.web.util.ServletRequestPathUtils.PATH_ATTRIBUTE;

import io.opentelemetry.context.Context;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.mock.web.MockFilterConfig;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockServletContext;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.support.StaticWebApplicationContext;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.pattern.PathPatternParser;

class HttpRouteSupportTest {
  private final StaticWebApplicationContext applicationContext = new StaticWebApplicationContext();
  private final DispatcherServlet dispatcherServlet = mock(DispatcherServlet.class);
  private final HttpRouteSupport support = new HttpRouteSupport();

  @BeforeEach
  void setUp() {
    applicationContext.getBeanFactory().registerSingleton("dispatcherServlet", dispatcherServlet);
    applicationContext.refresh();
    MockServletContext servletContext = new MockServletContext();
    servletContext.setAttribute(
        WebApplicationContext.ROOT_WEB_APPLICATION_CONTEXT_ATTRIBUTE, applicationContext);
    support.onFilterInit(new MockFilterConfig(servletContext));
  }

  @AfterEach
  void tearDown() {
    applicationContext.close();
  }

  @Test
  void refreshDuringLookupDoesNotReplaceCapturedMappings() throws NoSuchMethodException {
    RequestMappingHandlerMapping original = mapping("/items/{original}", true);
    RequestMappingHandlerMapping replacement = mapping("/items/{replacement}", false);
    refresh(original);
    MockHttpServletRequest request =
        new MockHttpServletRequest("GET", "/items/42") {
          private boolean refreshOnPathRead = true;

          @Override
          public Object getAttribute(String name) {
            if (PATH_ATTRIBUTE.equals(name) && refreshOnPathRead) {
              refreshOnPathRead = false;
              refresh(replacement);
              assertThat(
                      support.getHttpRoute(
                          Context.root(), new MockHttpServletRequest("GET", "/items/42")))
                  .isEqualTo("/items/{replacement}");
            }
            return super.getAttribute(name);
          }
        };
    Object previousPath = new Object();
    request.setAttribute(PATH_ATTRIBUTE, previousPath);

    assertThat(support.getHttpRoute(Context.root(), request)).isEqualTo("/items/{original}");
    assertThat(request.getAttribute(PATH_ATTRIBUTE)).isSameAs(previousPath);
  }

  @Test
  void refreshToLegacyMappingsDoesNotParseRequestPath() throws NoSuchMethodException {
    refresh(mapping("/items/{pattern}", true));
    assertThat(support.getHttpRoute(Context.root(), new MockHttpServletRequest("GET", "/items/42")))
        .isEqualTo("/items/{pattern}");
    refresh(mapping("/items/{legacy}", false));
    MockHttpServletRequest request = spy(new MockHttpServletRequest("GET", "/items/42"));

    assertThat(support.getHttpRoute(Context.root(), request)).isEqualTo("/items/{legacy}");
    verify(request, never()).setAttribute(eq(PATH_ATTRIBUTE), any());
  }

  private RequestMappingHandlerMapping mapping(String route, boolean pathPatterns)
      throws NoSuchMethodException {
    RequestMappingHandlerMapping mapping = new RequestMappingHandlerMapping();
    mapping.setPatternParser(pathPatterns ? new PathPatternParser() : null);
    mapping.setApplicationContext(applicationContext);
    mapping.afterPropertiesSet();
    mapping.registerMapping(
        RequestMappingInfo.paths(route).options(mapping.getBuilderConfiguration()).build(),
        new Controller(),
        Controller.class.getMethod("handle"));
    return mapping;
  }

  // Mockito's inline mock maker supports the final DispatcherServlet accessor.
  @SuppressWarnings("CannotMockMethod")
  private void refresh(RequestMappingHandlerMapping mapping) {
    when(dispatcherServlet.getHandlerMappings()).thenReturn(singletonList(mapping));
    applicationContext.publishEvent(new ContextRefreshedEvent(applicationContext));
  }

  static class Controller {
    public void handle() {}
  }
}
