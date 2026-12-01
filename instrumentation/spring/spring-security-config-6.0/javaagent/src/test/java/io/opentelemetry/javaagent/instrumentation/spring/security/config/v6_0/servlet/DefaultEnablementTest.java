/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.security.config.v6_0.servlet;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.incubating.UserIncubatingAttributes.USER_NAME;
import static io.opentelemetry.semconv.incubating.UserIncubatingAttributes.USER_ROLES;
import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

@SpringJUnitConfig(DefaultEnablementTest.TestConfiguration.class)
class DefaultEnablementTest {

  private static final boolean CAPTURE_USER_NAME =
      Boolean.getBoolean("otel.instrumentation.common.capture-user-name");
  private static final boolean CAPTURE_USER_ROLES =
      Boolean.getBoolean("otel.instrumentation.common.capture-user-roles");

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void defaultEnablement(@Autowired ApplicationContext context) throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/");
    MockHttpServletResponse response = new MockHttpServletResponse();
    MockFilterChain terminalChain = new MockFilterChain();
    SecurityContext securityContext = SecurityContextHolder.createEmptyContext();
    securityContext.setAuthentication(
        UsernamePasswordAuthenticationToken.authenticated(
            "alice", null, AuthorityUtils.createAuthorityList("ROLE_USER")));
    new RequestAttributeSecurityContextRepository().saveContext(securityContext, request, response);
    Filter filter = context.getBean("springSecurityFilterChain", Filter.class);

    testing.runWithSpan("parent", () -> filter.doFilter(request, response, terminalChain));
    assertThat(terminalChain.getRequest()).isNotNull();
    assertThat(response.getStatus()).isEqualTo(200);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("parent")
                .hasAttributesSatisfyingExactly(
                    equalTo(USER_NAME, CAPTURE_USER_NAME ? "alice" : null),
                    equalTo(USER_ROLES, CAPTURE_USER_ROLES ? singletonList("USER") : null))));
  }

  @Configuration
  @EnableWebSecurity
  static class TestConfiguration {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
      return http.securityContext(config ->
              config.securityContextRepository(new RequestAttributeSecurityContextRepository()))
          .authorizeHttpRequests(config -> config.anyRequest().authenticated())
          .build();
    }
  }
}
