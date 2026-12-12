/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.SqlClientAttributesExtractor;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;

class RdsDataSqlAttributesGetterTest {

  @ParameterizedTest
  @MethodSource("errors")
  void extractsErrorType(Throwable error, String expectedErrorType) {
    RdsDataSqlAttributesGetter getter = new RdsDataSqlAttributesGetter();
    ExecutionAttributes request = new ExecutionAttributes();

    assertThat(getter.getErrorType(request, null, error)).isEqualTo(expectedErrorType);

    AttributesBuilder attributes = Attributes.builder();
    SqlClientAttributesExtractor.create(getter)
        .onEnd(attributes, Context.root(), request, null, error);

    assertThat(attributes.build().get(ERROR_TYPE)).isEqualTo(expectedErrorType);
  }

  private static Stream<Arguments> errors() {
    return Stream.of(
        argumentSet(
            "defined service code",
            AwsServiceException.builder()
                .awsErrorDetails(AwsErrorDetails.builder().errorCode("DatabaseErrorException").build())
                .build(),
            "DatabaseErrorException"),
        argumentSet(
            "absent error details",
            AwsServiceException.builder().build(),
            AwsServiceException.class.getName()),
        argumentSet(
            "absent service code",
            AwsServiceException.builder()
                .awsErrorDetails(AwsErrorDetails.builder().build())
                .build(),
            AwsServiceException.class.getName()),
        argumentSet(
            "empty service code",
            AwsServiceException.builder()
                .awsErrorDetails(AwsErrorDetails.builder().errorCode("").build())
                .build(),
            AwsServiceException.class.getName()),
        argumentSet(
            "non-service failure",
            new IllegalStateException("test"),
            IllegalStateException.class.getName()),
        argumentSet("no failure", null, null));
  }
}
