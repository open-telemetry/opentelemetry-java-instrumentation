/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;

class RdsDataSqlAttributesGetterTest {

  @ParameterizedTest
  @MethodSource("errorsWithoutServiceCode")
  void fallsBackToExceptionClass(Throwable error) {
    RdsDataSqlAttributesGetter getter = new RdsDataSqlAttributesGetter();

    assertThat(getter.getErrorType(new ExecutionAttributes(), null, error))
        .isEqualTo(error.getClass().getName());
  }

  private static Stream<Arguments> errorsWithoutServiceCode() {
    return Stream.of(
        argumentSet("absent error details", AwsServiceException.builder().build()),
        argumentSet(
            "absent service code",
            AwsServiceException.builder()
                .awsErrorDetails(AwsErrorDetails.builder().build())
                .build()),
        argumentSet(
            "empty service code",
            AwsServiceException.builder()
                .awsErrorDetails(AwsErrorDetails.builder().errorCode("").build())
                .build()),
        argumentSet("non-service failure", new IllegalStateException("test")));
  }
}
