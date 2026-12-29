/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v3_0;

import static io.opentelemetry.semconv.DbAttributes.DB_RESPONSE_STATUS_CODE;
import static java.util.Collections.emptyList;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.DbClientAttributesExtractor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import redis.clients.jedis.Connection;
import redis.clients.jedis.Protocol;
import redis.clients.jedis.exceptions.JedisConnectionException;
import redis.clients.jedis.exceptions.JedisDataException;

class JedisErrorTypeTest {

  @Test
  void confirmedServerErrorUsesPrefix() {
    JedisDataException serverError = new JedisDataException("WRONGTYPE details");
    JedisRequest request = requestFor(serverError);

    assertThat(new JedisDbAttributesGetter().getErrorType(request, null, serverError))
        .isEqualTo("WRONGTYPE");
    assertThat(extractedResponseStatusCode(request, serverError)).isEqualTo("WRONGTYPE");
  }

  @Test
  void unconfirmedServerErrorKeepsExceptionClassFallback() {
    JedisDataException serverError = new JedisDataException("WRONGTYPE details");
    JedisDataException error = new JedisDataException("WRONGTYPE details");
    JedisRequest request = requestFor(serverError);

    assertThat(new JedisDbAttributesGetter().getErrorType(request, null, error))
        .isEqualTo(error.getClass().getName());
    assertThat(extractedResponseStatusCode(request, error)).isNull();
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "WRONGTYPEé details"})
  void unusableServerErrorPrefixKeepsExceptionClassFallback(String message) {
    JedisDataException serverError = new JedisDataException(message);
    JedisRequest request = requestFor(serverError);

    assertThat(JedisServerError.errorType(serverError)).isNull();
    assertThat(new JedisDbAttributesGetter().getErrorType(request, null, serverError))
        .isEqualTo(serverError.getClass().getName());
    assertThat(extractedResponseStatusCode(request, serverError)).isNull();
    JedisDataException dedicatedError = new JedisDataException(message) {};
    assertThat(extractedResponseStatusCode(requestFor(dedicatedError), dedicatedError)).isNull();
  }

  @Test
  void dedicatedServerErrorKeepsExceptionClassFallback() {
    JedisDataException serverError = new JedisDataException("MOVED 1 127.0.0.1:6379") {};
    JedisRequest request = requestFor(serverError);

    assertThat(JedisServerError.errorType(serverError)).isNull();
    assertThat(new JedisDbAttributesGetter().getErrorType(request, null, serverError))
        .isEqualTo(serverError.getClass().getName());
    assertThat(extractedResponseStatusCode(request, serverError)).isEqualTo("MOVED");
  }

  @Test
  void unconfirmedDedicatedErrorHasNoResponseStatusCode() {
    JedisDataException serverError = new JedisDataException("MOVED details") {};
    JedisDataException error = new JedisDataException("MOVED details") {};
    JedisRequest request = requestFor(serverError);

    assertThat(new JedisDbAttributesGetter().getErrorType(request, null, error))
        .isEqualTo(error.getClass().getName());
    assertThat(extractedResponseStatusCode(request, error)).isNull();
  }

  @Test
  void confirmedNonDataExceptionHasNoResponseStatusCode() {
    JedisConnectionException error = new JedisConnectionException("MOVED details");
    JedisRequest request = requestFor(error);

    assertThat(new JedisDbAttributesGetter().getErrorType(request, null, error))
        .isEqualTo(error.getClass().getName());
    assertThat(extractedResponseStatusCode(request, error)).isNull();
  }

  @Test
  void clientFailureKeepsExceptionClassFallback() {
    JedisDataException serverError = new JedisDataException("WRONGTYPE details");
    JedisConnectionException error = new JedisConnectionException("client failure");
    JedisRequest request = requestFor(serverError);

    assertThat(new JedisDbAttributesGetter().getErrorType(request, null, error))
        .isEqualTo(error.getClass().getName());
    assertThat(extractedResponseStatusCode(request, error)).isNull();
  }

  @Test
  void successfulCommandHasNoErrorType() {
    JedisRequest request = requestFor(new JedisDataException("WRONGTYPE details"));

    assertThat(new JedisDbAttributesGetter().getErrorType(request, null, null)).isNull();
    assertThat(extractedResponseStatusCode(request, null)).isNull();
  }

  private static String extractedResponseStatusCode(JedisRequest request, Throwable error) {
    AttributesBuilder attributes = Attributes.builder();
    DbClientAttributesExtractor.create(new JedisDbAttributesGetter())
        .onEnd(attributes, Context.root(), request, null, error);
    return attributes.build().get(DB_RESPONSE_STATUS_CODE);
  }

  private static JedisRequest requestFor(Throwable serverError) {
    JedisRequest request = JedisRequest.create(new Connection(), Protocol.Command.GET, emptyList());
    request.setServerErrorContext(error -> error == serverError);
    return request;
  }
}
