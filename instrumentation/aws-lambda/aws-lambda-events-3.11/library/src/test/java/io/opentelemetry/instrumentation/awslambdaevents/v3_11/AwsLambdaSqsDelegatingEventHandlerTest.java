/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awslambdaevents.v3_11;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import io.opentelemetry.instrumentation.awslambdaevents.v2_2.AbstractAwsLambdaSqsEventHandlerTest;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import org.junit.jupiter.api.extension.RegisterExtension;

class AwsLambdaSqsDelegatingEventHandlerTest extends AbstractAwsLambdaSqsEventHandlerTest {

  @RegisterExtension
  static final InstrumentationExtension testing =
      LibraryInstrumentationExtension.builder()
          .allowAdditionalSpanScopes("io.opentelemetry.aws-lambda-core-1.0")
          .build();

  @Override
  protected RequestHandler<SQSEvent, SQSBatchResponse> handler() {
    return new DelegatingHandler(testing.getOpenTelemetrySdk());
  }

  @Override
  protected InstrumentationExtension testing() {
    return testing;
  }

  @Override
  protected String instrumentationName() {
    return TracingSqsEventHandler.INSTRUMENTATION_NAME;
  }

  private static class DelegatingHandler extends TracingSqsEventHandler {
    private final TracingSqsEventHandler delegate;

    DelegatingHandler(OpenTelemetrySdk openTelemetrySdk) {
      super(openTelemetrySdk);
      delegate = new TestHandler(openTelemetrySdk);
    }

    @Override
    protected SQSBatchResponse handleEvent(SQSEvent event, Context context) {
      return delegate.doHandleRequest(event, context);
    }
  }

  private static class TestHandler extends TracingSqsEventHandler {

    TestHandler(OpenTelemetrySdk openTelemetrySdk) {
      super(openTelemetrySdk);
    }

    @Override
    protected SQSBatchResponse handleEvent(SQSEvent event, Context context) {
      return null;
    }
  }
}
