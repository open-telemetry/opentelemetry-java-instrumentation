/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awslambdacore.v1_0.internal;

import static io.opentelemetry.semconv.incubating.CloudIncubatingAttributes.CLOUD_RESOURCE_ID;
import static java.util.Collections.emptyMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.amazonaws.services.lambda.runtime.Context;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.instrumentation.awslambdacore.v1_0.AwsLambdaRequest;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class AwsLambdaFunctionAttributesExtractorTest {

  @ParameterizedTest
  @MethodSource("resourceIds")
  void extractsResourceId(String arn, String functionVersion, String expectedResourceId) {
    assertThat(resourceId(arn, functionVersion)).isEqualTo(expectedResourceId);
  }

  private static Stream<Arguments> resourceIds() {
    return Stream.of(
        Arguments.argumentSet(
            "resolves alias to function version",
            "arn:aws:lambda:us-east-1:123456789:function:test:prod",
            "42",
            "arn:aws:lambda:us-east-1:123456789:function:test:42"),
        Arguments.argumentSet(
            "preserves numeric version qualifier",
            "arn:aws:lambda:us-east-1:123456789:function:test:42",
            "43",
            "arn:aws:lambda:us-east-1:123456789:function:test:42"),
        Arguments.argumentSet(
            "preserves unqualified ARN",
            "arn:aws:lambda:us-east-1:123456789:function:test",
            "42",
            "arn:aws:lambda:us-east-1:123456789:function:test"),
        Arguments.argumentSet(
            "preserves alias when function version is unavailable",
            "arn:aws:lambda:us-east-1:123456789:function:test:prod",
            null,
            "arn:aws:lambda:us-east-1:123456789:function:test:prod"));
  }

  private static String resourceId(String arn, String functionVersion) {
    Context awsContext = mock(Context.class);
    when(awsContext.getAwsRequestId()).thenReturn("request-id");
    when(awsContext.getInvokedFunctionArn()).thenReturn(arn);
    when(awsContext.getFunctionVersion()).thenReturn(functionVersion);

    AttributesBuilder attributesBuilder = Attributes.builder();
    new AwsLambdaFunctionAttributesExtractor()
        .onStart(
            attributesBuilder,
            io.opentelemetry.context.Context.root(),
            AwsLambdaRequest.create(awsContext, new Object(), emptyMap()));
    Attributes attributes = attributesBuilder.build();
    return attributes.get(CLOUD_RESOURCE_ID);
  }
}
