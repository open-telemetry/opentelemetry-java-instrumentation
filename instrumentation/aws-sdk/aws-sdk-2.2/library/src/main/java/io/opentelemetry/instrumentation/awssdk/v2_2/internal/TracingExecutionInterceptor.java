/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import static io.opentelemetry.instrumentation.awssdk.v2_2.internal.AwsSdkRequestType.DYNAMODB;
import static io.opentelemetry.instrumentation.awssdk.v2_2.internal.AwsSdkRequestType.RDS_DATA;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Collections.emptyList;
import static java.util.stream.Collectors.joining;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.api.logs.Logger;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.contrib.awsxray.propagator.AwsXrayPropagator;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.internal.InstrumenterUtil;
import io.opentelemetry.instrumentation.api.internal.SpanKey;
import io.opentelemetry.instrumentation.api.internal.Timer;
import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import software.amazon.awssdk.auth.signer.AwsSignerExecutionAttribute;
import software.amazon.awssdk.awscore.AwsResponse;
import software.amazon.awssdk.core.ClientType;
import software.amazon.awssdk.core.SdkRequest;
import software.amazon.awssdk.core.SdkResponse;
import software.amazon.awssdk.core.interceptor.Context;
import software.amazon.awssdk.core.interceptor.ExecutionAttribute;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;
import software.amazon.awssdk.core.interceptor.ExecutionInterceptor;
import software.amazon.awssdk.core.interceptor.SdkExecutionAttribute;
import software.amazon.awssdk.http.SdkHttpRequest;
import software.amazon.awssdk.http.SdkHttpResponse;

/**
 * AWS request execution interceptor.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
public final class TracingExecutionInterceptor implements ExecutionInterceptor {

  // copied from AwsIncubatingAttributes
  static final AttributeKey<String> AWS_REQUEST_ID = AttributeKey.stringKey("aws.request_id");

  // the class name is part of the attribute name, so that it will be shaded when used in javaagent
  // instrumentation, and won't conflict with usage outside javaagent instrumentation
  private static final ExecutionAttribute<io.opentelemetry.context.Context> CONTEXT_ATTRIBUTE =
      new ExecutionAttribute<>(TracingExecutionInterceptor.class.getName() + ".Context");
  private static final ExecutionAttribute<io.opentelemetry.context.Context>
      PARENT_CONTEXT_ATTRIBUTE =
          new ExecutionAttribute<>(TracingExecutionInterceptor.class.getName() + ".ParentContext");
  private static final ExecutionAttribute<Scope> SCOPE_ATTRIBUTE =
      new ExecutionAttribute<>(TracingExecutionInterceptor.class.getName() + ".Scope");
  private static final ExecutionAttribute<AwsSdkRequest> AWS_SDK_REQUEST_ATTRIBUTE =
      new ExecutionAttribute<>(TracingExecutionInterceptor.class.getName() + ".AwsSdkRequest");
  static final ExecutionAttribute<SdkHttpRequest> SDK_HTTP_REQUEST_ATTRIBUTE =
      new ExecutionAttribute<>(TracingExecutionInterceptor.class.getName() + ".SdkHttpRequest");
  static final ExecutionAttribute<SdkRequest> SDK_REQUEST_ATTRIBUTE =
      new ExecutionAttribute<>(TracingExecutionInterceptor.class.getName() + ".SdkRequest");
  private static final ExecutionAttribute<List<io.opentelemetry.context.Context>>
      BATCH_MESSAGE_CONTEXTS_ATTRIBUTE =
          new ExecutionAttribute<>(
              TracingExecutionInterceptor.class.getName() + ".BatchMessageContexts");
  private static final ExecutionAttribute<RequestSpanFinisher> REQUEST_FINISHER_ATTRIBUTE =
      new ExecutionAttribute<>(TracingExecutionInterceptor.class.getName() + ".RequestFinisher");
  private static final ExecutionAttribute<Timer> REQUEST_TIMER_ATTRIBUTE =
      new ExecutionAttribute<>(TracingExecutionInterceptor.class.getName() + ".RequestTimer");
  static final ExecutionAttribute<TracingList> TRACING_MESSAGES_ATTRIBUTE =
      new ExecutionAttribute<>(TracingExecutionInterceptor.class.getName() + ".TracingMessages");
  private static final ExecutionAttribute<SdkHttpResponse> SDK_HTTP_RESPONSE_ATTRIBUTE =
      new ExecutionAttribute<>(TracingExecutionInterceptor.class.getName() + ".SdkHttpResponse");
  private static final ExecutionAttribute<SdkResponse> SDK_RESPONSE_ATTRIBUTE =
      new ExecutionAttribute<>(TracingExecutionInterceptor.class.getName() + ".SdkResponse");
  private static final RequestHeaderSetter requestHeaderSetter = new RequestHeaderSetter();

  private final Instrumenter<ExecutionAttributes, Response> requestInstrumenter;
  private final Instrumenter<SqsReceiveRequest, Response> consumerReceiveInstrumenter;
  private final Instrumenter<SqsProcessRequest, Response> consumerProcessInstrumenter;
  private final Instrumenter<SqsCreateRequest, Void> producerCreateInstrumenter;
  private final Instrumenter<ExecutionAttributes, Response> producerInstrumenter;
  private final Instrumenter<ExecutionAttributes, Response> settleInstrumenter;
  private final Instrumenter<ExecutionAttributes, Response> dynamoDbInstrumenter;
  private final Instrumenter<ExecutionAttributes, Response> rdsDataInstrumenter;
  private final Instrumenter<ExecutionAttributes, Response> bedrockRuntimeInstrumenter;
  private final Logger eventLogger;

  static final AttributeKey<String> HTTP_ERROR_MSG =
      AttributeKey.stringKey("aws.http.error_message");
  static final String HTTP_FAILURE_EVENT = "HTTP request failure";
  // only this many bytes of an error response body are recorded in the span event
  static final int ERROR_SIZE_LIMIT = 32 * 1024;

  Instrumenter<SqsReceiveRequest, Response> getConsumerReceiveInstrumenter() {
    return consumerReceiveInstrumenter;
  }

  Instrumenter<SqsProcessRequest, Response> getConsumerProcessInstrumenter() {
    return consumerProcessInstrumenter;
  }

  @Nullable
  TextMapPropagator getMessagingPropagator() {
    return messagingPropagator;
  }

  boolean shouldUseXrayPropagator() {
    return useXrayPropagator;
  }

  static void setBatchMessageContexts(
      ExecutionAttributes executionAttributes,
      List<io.opentelemetry.context.Context> creationContexts) {
    executionAttributes.putAttribute(BATCH_MESSAGE_CONTEXTS_ATTRIBUTE, creationContexts);
  }

  static List<io.opentelemetry.context.Context> getBatchMessageContexts(
      ExecutionAttributes executionAttributes) {
    List<io.opentelemetry.context.Context> creationContexts =
        executionAttributes.getAttribute(BATCH_MESSAGE_CONTEXTS_ATTRIBUTE);
    return creationContexts != null ? creationContexts : emptyList();
  }

  @Nullable private final TextMapPropagator messagingPropagator;
  private final boolean useXrayPropagator;
  private final boolean recordIndividualHttpError;
  private final boolean genAiCaptureMessageContent;
  private final boolean messageCreateSpansEnabled;
  private final FieldMapper fieldMapper;

  @SuppressWarnings("TooManyParameters") // internal method
  public TracingExecutionInterceptor(
      Instrumenter<ExecutionAttributes, Response> requestInstrumenter,
      Instrumenter<SqsReceiveRequest, Response> consumerReceiveInstrumenter,
      Instrumenter<SqsProcessRequest, Response> consumerProcessInstrumenter,
      Instrumenter<SqsCreateRequest, Void> producerCreateInstrumenter,
      Instrumenter<ExecutionAttributes, Response> producerInstrumenter,
      Instrumenter<ExecutionAttributes, Response> settleInstrumenter,
      Instrumenter<ExecutionAttributes, Response> dynamoDbInstrumenter,
      Instrumenter<ExecutionAttributes, Response> rdsDataInstrumenter,
      Instrumenter<ExecutionAttributes, Response> bedrockRuntimeInstrumenter,
      Logger eventLogger,
      boolean captureExperimentalSpanAttributes,
      TextMapPropagator messagingPropagator,
      boolean useXrayPropagator,
      boolean recordIndividualHttpError,
      boolean genAiCaptureMessageContent,
      boolean messageCreateSpansEnabled) {
    this.requestInstrumenter = requestInstrumenter;
    this.consumerReceiveInstrumenter = consumerReceiveInstrumenter;
    this.consumerProcessInstrumenter = consumerProcessInstrumenter;
    this.producerCreateInstrumenter = producerCreateInstrumenter;
    this.producerInstrumenter = producerInstrumenter;
    this.settleInstrumenter = settleInstrumenter;
    this.dynamoDbInstrumenter = dynamoDbInstrumenter;
    this.rdsDataInstrumenter = rdsDataInstrumenter;
    this.bedrockRuntimeInstrumenter = bedrockRuntimeInstrumenter;
    this.eventLogger = eventLogger;
    this.messagingPropagator = messagingPropagator;
    this.useXrayPropagator = useXrayPropagator;
    this.recordIndividualHttpError = recordIndividualHttpError;
    this.genAiCaptureMessageContent = genAiCaptureMessageContent;
    this.messageCreateSpansEnabled = messageCreateSpansEnabled;
    this.fieldMapper = new FieldMapper(captureExperimentalSpanAttributes);
  }

  @Override
  @SuppressWarnings("deprecation") // need to access deprecated signer
  public SdkRequest modifyRequest(
      Context.ModifyRequest context, ExecutionAttributes executionAttributes) {

    // This is the latest point where we can start the span, since we might need to inject
    // it into the request payload. This means that HTTP attributes need to be captured later.

    io.opentelemetry.context.Context parentOtelContext = io.opentelemetry.context.Context.current();
    SdkRequest request = context.request();

    // the request has already been modified, duplicate interceptor?
    if (executionAttributes.getAttribute(SDK_REQUEST_ATTRIBUTE) != null) {
      return request;
    }

    // Ignore presign request. These requests don't run all interceptor methods and the span created
    // here would never be ended and scope closed.
    if (executionAttributes.getAttribute(AwsSignerExecutionAttribute.PRESIGNER_EXPIRATION)
        != null) {
      return request;
    }

    SdkRequest preparedRequest =
        SqsAccess.prepareBatchRequest(
            request,
            executionAttributes,
            parentOtelContext,
            producerCreateInstrumenter,
            useXrayPropagator,
            messagingPropagator,
            messageCreateSpansEnabled);
    if (preparedRequest != null) {
      request = preparedRequest;
    }

    executionAttributes.putAttribute(SDK_REQUEST_ATTRIBUTE, request);
    AwsSdkRequest awsSdkRequest = AwsSdkRequest.ofSdkRequest(request);
    executionAttributes.putAttribute(AWS_SDK_REQUEST_ATTRIBUTE, awsSdkRequest);
    Instrumenter<ExecutionAttributes, Response> instrumenter =
        getInstrumenter(parentOtelContext, request, awsSdkRequest);

    if (!instrumenter.shouldStart(parentOtelContext, executionAttributes)) {
      // NB: We also skip injection in case we don't start.
      return request;
    }

    BedrockRuntimeAccess.maybeParseInvokeModelRequest(executionAttributes, request);

    RequestSpanFinisher requestFinisher;
    io.opentelemetry.context.Context otelContext;
    Timer requestTimer = Timer.start();
    // Skip creating request span for SqsClient.receiveMessage if there is no parent span and also
    // suppress the span from the underlying http client. Request/http client span appears in a
    // separate trace from message producer/consumer spans if there is no parent span just having
    // a trace with only the request/http client span isn't useful.
    if (Span.fromContextOrNull(parentOtelContext) == null
        && "software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest"
            .equals(request.getClass().getName())) {
      otelContext =
          InstrumenterUtil.suppressSpan(instrumenter, parentOtelContext, executionAttributes);
      requestFinisher =
          (finisherOtelContext, finisherExecutionAttributes, response, exception) -> {
            // generate request span when there was an error
            if (exception != null
                && instrumenter.shouldStart(finisherOtelContext, finisherExecutionAttributes)) {
              InstrumenterUtil.startAndEnd(
                  instrumenter,
                  finisherOtelContext,
                  finisherExecutionAttributes,
                  response,
                  exception,
                  requestTimer.startTime(),
                  requestTimer.now());
            }
          };
    } else {
      otelContext = instrumenter.start(parentOtelContext, executionAttributes);
      requestFinisher = instrumenter::end;
    }

    executionAttributes.putAttribute(PARENT_CONTEXT_ATTRIBUTE, parentOtelContext);
    executionAttributes.putAttribute(CONTEXT_ATTRIBUTE, otelContext);
    executionAttributes.putAttribute(REQUEST_FINISHER_ATTRIBUTE, requestFinisher);
    executionAttributes.putAttribute(REQUEST_TIMER_ATTRIBUTE, requestTimer);

    Span span = Span.fromContext(otelContext);

    try {
      if (awsSdkRequest != null) {
        executionAttributes.putAttribute(AWS_SDK_REQUEST_ATTRIBUTE, awsSdkRequest);
        fieldMapper.mapToAttributes(request, awsSdkRequest, span);
      }
    } catch (Throwable t) {
      requestFinisher.finish(otelContext, executionAttributes, null, t);
      clearAttributes(executionAttributes);
      throw t;
    }

    SdkRequest modifiedRequest =
        SqsAccess.modifyRequest(request, otelContext, useXrayPropagator, messagingPropagator);
    if (modifiedRequest != null) {
      return modifiedRequest;
    }
    modifiedRequest = SnsAccess.modifyRequest(request, otelContext, messagingPropagator);
    if (modifiedRequest != null) {
      return modifiedRequest;
    }
    modifiedRequest = LambdaAccess.modifyRequest(request, otelContext);
    if (modifiedRequest != null) {
      return modifiedRequest;
    }

    if (BedrockRuntimeAccess.isBedrockRuntimeRequest(request)) {
      BedrockRuntimeAccess.recordRequestEvents(
          otelContext, eventLogger, executionAttributes, request, genAiCaptureMessageContent);
    }

    // Insert other special handling here, following the same pattern as SQS and SNS.

    return request;
  }

  @Override
  public void afterMarshalling(
      Context.AfterMarshalling context, ExecutionAttributes executionAttributes) {
    // the request has already been modified, duplicate interceptor?
    if (executionAttributes.getAttribute(SCOPE_ATTRIBUTE) != null) {
      return;
    }

    io.opentelemetry.context.Context otelContext = getContext(executionAttributes);
    if (otelContext != null
        && executionAttributes
            .getAttribute(SdkExecutionAttribute.CLIENT_TYPE)
            .equals(ClientType.SYNC)) {
      // We can only activate context for synchronous clients, which allows downstream
      // instrumentation like Apache to know about the SDK span.
      executionAttributes.putAttribute(SCOPE_ATTRIBUTE, otelContext.makeCurrent());
    }
  }

  @Override
  public void beforeTransmission(
      Context.BeforeTransmission context, ExecutionAttributes executionAttributes) {
    // In beforeTransmission we get access to the finalized http request, including modifications
    // performed by other interceptors and the message signature.
    // It is unlikely that further modifications are performed by the http client performing the
    // request given that this would require the signature to be regenerated.
    //
    // Since we merge the HTTP attributes into an already started span instead of creating a
    // full child span, we have to do some dirty work here.
    //
    // As per HTTP conventions, we should actually only create spans for the "physical" requests but
    // not for the encompassing logical request, see
    // https://github.com/open-telemetry/opentelemetry-specification/blob/v1.20.0/specification/trace/semantic_conventions/http.md#http-request-retries-and-redirects
    // Specific AWS SDK conventions also don't mention this peculiar hybrid span convention, see
    // https://github.com/open-telemetry/opentelemetry-specification/blob/v1.20.0/specification/trace/semantic_conventions/instrumentation/aws-sdk.md
    //
    // TODO: Consider removing net+http conventions & relying on lower-level client instrumentation

    io.opentelemetry.context.Context otelContext = getContext(executionAttributes);
    if (otelContext == null) {
      // No context, no sense in doing anything else (but this is not expected)
      return;
    }

    SdkHttpRequest httpRequest = context.httpRequest();
    executionAttributes.putAttribute(SDK_HTTP_REQUEST_ATTRIBUTE, httpRequest);
    // every attempt passes here, so a response stored before this point is from an earlier attempt
    executionAttributes.putAttribute(SDK_HTTP_RESPONSE_ATTRIBUTE, null);
    executionAttributes.putAttribute(SDK_RESPONSE_ATTRIBUTE, null);

    // We ought to pass the parent of otelContext here, but we didn't store it, and it shouldn't
    // make a difference (unless we start supporting the http.resend_count attribute in this
    // instrumentation, which, logically, we can't on this level of abstraction)
    onHttpRequestAvailable(executionAttributes, otelContext, Span.fromContext(otelContext));
  }

  private static void onHttpResponseAvailable(
      ExecutionAttributes executionAttributes,
      io.opentelemetry.context.Context otelContext,
      Span span,
      SdkHttpResponse httpResponse) {
    // For the httpAttributesExtractor dance, see afterMarshalling
    AttributesBuilder builder = Attributes.builder(); // NB: UnsafeAttributes are package-private
    AwsSdkInstrumenterFactory.httpAttributesExtractor.onEnd(
        builder, otelContext, executionAttributes, new Response(httpResponse), null);
    span.setAllAttributes(builder.build());
  }

  private static void onHttpRequestAvailable(
      ExecutionAttributes executionAttributes,
      io.opentelemetry.context.Context parentContext,
      Span span) {
    AttributesBuilder builder = Attributes.builder(); // NB: UnsafeAttributes are package-private
    AwsSdkInstrumenterFactory.httpAttributesExtractor.onStart(
        builder, parentContext, executionAttributes);
    span.setAllAttributes(builder.build());
  }

  @Override
  public SdkHttpRequest modifyHttpRequest(
      Context.ModifyHttpRequest context, ExecutionAttributes executionAttributes) {

    SdkHttpRequest httpRequest = context.httpRequest();

    if (!useXrayPropagator) {
      return httpRequest;
    }

    io.opentelemetry.context.Context otelContext = getContext(executionAttributes);
    if (otelContext == null) {
      return httpRequest;
    }

    SdkHttpRequest.Builder builder = httpRequest.toBuilder();
    AwsXrayPropagator.getInstance().inject(otelContext, builder, requestHeaderSetter);
    return builder.build();
  }

  @Override
  public Optional<InputStream> modifyHttpResponseContent(
      Context.ModifyHttpResponse context, ExecutionAttributes executionAttributes) {
    Optional<InputStream> responseBody = context.responseBody();
    if (recordIndividualHttpError) {
      InputStream errorBody = recordHttpErrorAsEvent(context, executionAttributes);
      if (errorBody != null) {
        return Optional.of(errorBody);
      }
    }
    return responseBody;
  }

  @Override
  public void afterUnmarshalling(
      Context.AfterUnmarshalling context, ExecutionAttributes executionAttributes) {
    // the SDK runs this only after the attempt's response was unmarshalled, and hands the same
    // SdkHttpResponse object to onExecutionFailure when a later interceptor throws
    executionAttributes.putAttribute(SDK_HTTP_RESPONSE_ATTRIBUTE, context.httpResponse());
  }

  @Override
  public SdkResponse modifyResponse(
      Context.ModifyResponse context, ExecutionAttributes executionAttributes) {
    // the SDK stores the response only after every modifyResponse returns, so when one of them
    // throws, onExecutionFailure still sees the response of an earlier attempt
    executionAttributes.putAttribute(SDK_RESPONSE_ATTRIBUTE, context.response());
    return context.response();
  }

  @Override
  public void afterExecution(
      Context.AfterExecution context, ExecutionAttributes executionAttributes) {

    if (executionAttributes.getAttribute(SDK_HTTP_REQUEST_ATTRIBUTE) != null) {
      // Other special handling could be shortcut-&&ed after this (false is returned if not
      // handled).
      Timer timer = executionAttributes.getAttribute(REQUEST_TIMER_ATTRIBUTE);
      SqsAccess.afterReceiveMessageExecution(context, executionAttributes, this, timer);
    }

    io.opentelemetry.context.Context otelContext = getContext(executionAttributes);
    if (otelContext != null) {
      // http request has been changed
      executionAttributes.putAttribute(SDK_HTTP_REQUEST_ATTRIBUTE, context.httpRequest());
      // if finishing throws, onExecutionFailure ends the span without handling this response again
      executionAttributes.putAttribute(SDK_HTTP_RESPONSE_ATTRIBUTE, null);

      finishWithResponse(
          otelContext, executionAttributes, context.response(), context.httpResponse(), null);
    }
    clearAttributes(executionAttributes);
  }

  private void finishWithResponse(
      io.opentelemetry.context.Context otelContext,
      ExecutionAttributes executionAttributes,
      @Nullable SdkResponse response,
      SdkHttpResponse httpResponse,
      @Nullable Throwable exception) {
    Span span = Span.fromContext(otelContext);
    if (response != null) {
      BedrockRuntimeAccess.maybeParseInvokeModelResponse(executionAttributes, response);
      onSdkResponse(otelContext, response, executionAttributes);
    } else {
      // without the SdkResponse the request id is read from the headers the SDK reads it from
      String requestId =
          httpResponse
              .firstMatchingHeader("x-amzn-RequestId")
              .orElseGet(() -> httpResponse.firstMatchingHeader("x-amz-request-id").orElse(null));
      if (requestId != null) {
        span.setAttribute(AWS_REQUEST_ID, requestId);
      }
    }
    onHttpResponseAvailable(executionAttributes, otelContext, span, httpResponse);
    RequestSpanFinisher finisher = executionAttributes.getAttribute(REQUEST_FINISHER_ATTRIBUTE);
    finisher.finish(
        otelContext,
        executionAttributes,
        new Response(httpResponse, response, otelContext),
        exception);
  }

  private void onSdkResponse(
      io.opentelemetry.context.Context otelContext,
      SdkResponse response,
      ExecutionAttributes executionAttributes) {
    Span span = Span.fromContext(otelContext);
    if (response instanceof AwsResponse) {
      span.setAttribute(AWS_REQUEST_ID, ((AwsResponse) response).responseMetadata().requestId());
    }
    if (BedrockRuntimeAccess.isBedrockRuntimeResponse(response)) {
      BedrockRuntimeAccess.recordResponseEvents(
          otelContext, eventLogger, executionAttributes, response, genAiCaptureMessageContent);
    }
    AwsSdkRequest sdkRequest = executionAttributes.getAttribute(AWS_SDK_REQUEST_ATTRIBUTE);
    if (sdkRequest != null) {
      fieldMapper.mapToAttributes(response, sdkRequest, span);
    }
  }

  // returns the response body reset to its start so that the SDK can still read it unchanged
  @Nullable
  private static InputStream recordHttpErrorAsEvent(
      Context.AfterTransmission context, ExecutionAttributes executionAttributes) {
    io.opentelemetry.context.Context otelContext = getContext(executionAttributes);
    if (otelContext != null) {
      Span span = Span.fromContext(otelContext);
      SdkHttpResponse response = context.httpResponse();

      if (response != null && !response.isSuccessful()) {
        int errorCode = response.statusCode();
        // we want to record the error message from http response
        Optional<InputStream> responseBody = context.responseBody();
        if (responseBody.isPresent()) {
          BufferedInputStream errorBody = new BufferedInputStream(responseBody.get());
          errorBody.mark(ERROR_SIZE_LIMIT);
          byte[] buffer = new byte[ERROR_SIZE_LIMIT];
          int size = 0;
          try {
            // a single read may return only part of the available bytes
            int read;
            while (size < ERROR_SIZE_LIMIT
                && (read = errorBody.read(buffer, size, ERROR_SIZE_LIMIT - size)) != -1) {
              size += read;
            }
            errorBody.reset();
          } catch (IOException e) {
            throw new UncheckedIOException(e);
          }
          String errorMsg =
              new BufferedReader(
                      new InputStreamReader(new ByteArrayInputStream(buffer, 0, size), UTF_8))
                  .lines()
                  .collect(joining("\n"));
          Attributes attributes =
              Attributes.of(
                  HTTP_RESPONSE_STATUS_CODE, Long.valueOf(errorCode), HTTP_ERROR_MSG, errorMsg);
          span.addEvent(HTTP_FAILURE_EVENT, attributes);
          return errorBody;
        }
      }
    }
    return null;
  }

  @Override
  public void onExecutionFailure(
      Context.FailedExecution context, ExecutionAttributes executionAttributes) {
    io.opentelemetry.context.Context otelContext = getContext(executionAttributes);
    if (otelContext != null) {
      SdkHttpResponse httpResponse = context.httpResponse().orElse(null);
      // an interceptor can throw after the last attempt received a response, for example a nested
      // call's exception from afterExecution, and the span should keep that response. The context
      // can also hold a response of an earlier attempt when a retry fails, so each one is used
      // only when it is the object this interceptor saw in the last attempt.
      if (httpResponse != null
          && httpResponse == executionAttributes.getAttribute(SDK_HTTP_RESPONSE_ATTRIBUTE)) {
        SdkResponse response = context.response().orElse(null);
        if (response != executionAttributes.getAttribute(SDK_RESPONSE_ATTRIBUTE)) {
          response = null;
        }
        try {
          finishWithResponse(
              otelContext, executionAttributes, response, httpResponse, context.exception());
        } catch (RuntimeException e) {
          // handling the response failed before the span ended, for example on an unparsable body
          RequestSpanFinisher finisher =
              executionAttributes.getAttribute(REQUEST_FINISHER_ATTRIBUTE);
          finisher.finish(otelContext, executionAttributes, null, context.exception());
        }
      } else {
        RequestSpanFinisher finisher = executionAttributes.getAttribute(REQUEST_FINISHER_ATTRIBUTE);
        finisher.finish(otelContext, executionAttributes, null, context.exception());
      }
    }
    clearAttributes(executionAttributes);
  }

  private static void clearAttributes(ExecutionAttributes executionAttributes) {
    Scope scope = executionAttributes.getAttribute(SCOPE_ATTRIBUTE);
    if (scope != null) {
      scope.close();
    }
    executionAttributes.putAttribute(CONTEXT_ATTRIBUTE, null);
    executionAttributes.putAttribute(PARENT_CONTEXT_ATTRIBUTE, null);
    executionAttributes.putAttribute(AWS_SDK_REQUEST_ATTRIBUTE, null);
    executionAttributes.putAttribute(SDK_HTTP_REQUEST_ATTRIBUTE, null);
    executionAttributes.putAttribute(REQUEST_FINISHER_ATTRIBUTE, null);
    executionAttributes.putAttribute(REQUEST_TIMER_ATTRIBUTE, null);
    executionAttributes.putAttribute(TRACING_MESSAGES_ATTRIBUTE, null);
    executionAttributes.putAttribute(SDK_HTTP_RESPONSE_ATTRIBUTE, null);
    executionAttributes.putAttribute(SDK_RESPONSE_ATTRIBUTE, null);
  }

  /**
   * Returns the {@link Context} stored in the {@link ExecutionAttributes}, or {@code null} if there
   * is no operation set.
   */
  static io.opentelemetry.context.Context getContext(ExecutionAttributes attributes) {
    return attributes.getAttribute(CONTEXT_ATTRIBUTE);
  }

  static io.opentelemetry.context.Context getParentContext(ExecutionAttributes attributes) {
    return attributes.getAttribute(PARENT_CONTEXT_ATTRIBUTE);
  }

  private Instrumenter<ExecutionAttributes, Response> getInstrumenter(
      io.opentelemetry.context.Context otelContext,
      SdkRequest request,
      AwsSdkRequest awsSdkRequest) {
    if (SqsAccess.isSqsProducerRequest(request)) {
      return producerInstrumenter;
    }
    if (SqsAccess.isSqsDeleteRequest(request)) {
      return settleInstrumenter;
    }
    // if there already is an active gen-ai span create a regular aws request span instead of
    // bedrock gen-ai span
    if (shouldUseBedrockRuntimeInstrumenter(otelContext, request)) {
      return bedrockRuntimeInstrumenter;
    }
    if (awsSdkRequest != null && awsSdkRequest.type() == DYNAMODB) {
      return dynamoDbInstrumenter;
    }
    if (awsSdkRequest != null && awsSdkRequest.type() == RDS_DATA) {
      return rdsDataInstrumenter;
    }
    return requestInstrumenter;
  }

  // visible for testing
  static boolean shouldUseBedrockRuntimeInstrumenter(
      io.opentelemetry.context.Context otelContext, SdkRequest request) {
    return BedrockRuntimeAccess.isBedrockRuntimeRequest(request)
        && SpanKey.GEN_AI_CLIENT.fromContextOrNull(otelContext) == null;
  }

  private interface RequestSpanFinisher {
    void finish(
        io.opentelemetry.context.Context otelContext,
        ExecutionAttributes executionAttributes,
        Response response,
        Throwable exception);
  }
}
