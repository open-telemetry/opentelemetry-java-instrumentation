/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.security.config.v6_0.webflux;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.incubating.UserIncubatingAttributes.USER_NAME;
import static io.opentelemetry.semconv.incubating.UserIncubatingAttributes.USER_ROLES;
import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.WebFilterChainProxy;
import reactor.core.publisher.Mono;

class DefaultEnablementTest {

  private static final boolean CAPTURE_USER_NAME =
      Boolean.getBoolean("otel.instrumentation.common.capture-user-name");
  private static final boolean CAPTURE_USER_ROLES =
      Boolean.getBoolean("otel.instrumentation.common.capture-user-roles");

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void defaultEnablement() {
    SecurityWebFilterChain chain =
        ServerHttpSecurity.http()
            .authorizeExchange(config -> config.anyExchange().authenticated())
            .build();
    WebFilterChainProxy filter = new WebFilterChainProxy(chain);
    MockServerWebExchange exchange =
        MockServerWebExchange.from(MockServerHttpRequest.get("/").build());
    Authentication authentication =
        UsernamePasswordAuthenticationToken.authenticated(
            "alice", null, AuthorityUtils.createAuthorityList("ROLE_USER"));

    testing.runWithSpan(
        "parent",
        () ->
            filter
                .filter(
                    exchange,
                    current ->
                        Mono.fromRunnable(() ->
                            current.getResponse().setStatusCode(HttpStatus.NO_CONTENT)))
                .contextWrite(ReactiveSecurityContextHolder.withAuthentication(authentication))
                .block(Duration.ofSeconds(10)));
    assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("parent")
                .hasAttributesSatisfyingExactly(
                    equalTo(USER_NAME, CAPTURE_USER_NAME ? "alice" : null),
                    equalTo(USER_ROLES, CAPTURE_USER_ROLES ? singletonList("USER") : null))));
  }
}
