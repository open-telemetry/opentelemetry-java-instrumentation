/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v1_11;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.satisfies;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PROTOCOL_VERSION;
import static io.opentelemetry.semconv.RpcAttributes.RPC_METHOD;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;
import static io.opentelemetry.semconv.incubating.AwsIncubatingAttributes.AWS_REQUEST_ID;
import static io.opentelemetry.semconv.incubating.AwsIncubatingAttributes.AWS_SQS_QUEUE_URL;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_DESTINATION_NAME;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_MESSAGE_ID;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_OPERATION_NAME;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_OPERATION_TYPE;
import static io.opentelemetry.semconv.incubating.RpcIncubatingAttributes.RPC_SERVICE;
import static io.opentelemetry.semconv.incubating.RpcIncubatingAttributes.RPC_SYSTEM;
import static java.util.Arrays.asList;
import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.auth.AWSStaticCredentialsProvider;
import com.amazonaws.auth.BasicAWSCredentials;
import com.amazonaws.client.builder.AwsClientBuilder;
import com.amazonaws.services.sqs.AmazonSQSAsync;
import com.amazonaws.services.sqs.AmazonSQSAsyncClient;
import com.amazonaws.services.sqs.AmazonSQSAsyncClientBuilder;
import com.amazonaws.services.sqs.model.Message;
import com.amazonaws.services.sqs.model.ReceiveMessageRequest;
import com.amazonaws.services.sqs.model.ReceiveMessageResult;
import com.amazonaws.services.sqs.model.SendMessageRequest;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import io.opentelemetry.sdk.testing.assertj.TraceAssert;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.elasticmq.rest.sqs.SQSRestServer;
import org.elasticmq.rest.sqs.SQSRestServerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@SuppressWarnings("deprecation") // using deprecated semconv
public abstract class AbstractSqsSuppressReceiveSpansTest extends AbstractAwsSdkTest {

  private static int sqsPort;
  private static SQSRestServer sqsRestServer;
  private static AmazonSQSAsync sqsClient;

  protected abstract AmazonSQSAsyncClientBuilder configureClient(
      AmazonSQSAsyncClientBuilder client);

  @BeforeEach
  void setUp() {
    sqsRestServer = SQSRestServerBuilder.withPort(0).withInterface("localhost").start();
    sqsPort = sqsRestServer.waitUntilStarted().localAddress().getPort();

    AWSStaticCredentialsProvider credentials =
        new AWSStaticCredentialsProvider(new BasicAWSCredentials("x", "x"));
    AwsClientBuilder.EndpointConfiguration endpointConfiguration =
        new AwsClientBuilder.EndpointConfiguration("http://localhost:" + sqsPort, "elasticmq");

    sqsClient =
        configureClient(AmazonSQSAsyncClient.asyncBuilder())
            .withCredentials(credentials)
            .withEndpointConfiguration(endpointConfiguration)
            .build();
  }

  @AfterEach
  void cleanUp() {
    if (sqsRestServer != null) {
      sqsRestServer.stopAndWait();
    }
  }

  @Test
  void testSimpleSqsProducerConsumerServices() {
    sqsClient.createQueue("testSdkSqs");

    SendMessageRequest send =
        new SendMessageRequest(
            "http://localhost:" + sqsPort + "/000000000000/testSdkSqs", "{\"type\": \"hello\"}");
    sqsClient.sendMessage(send);
    ReceiveMessageResult receiveMessageResult =
        sqsClient.receiveMessage("http://localhost:" + sqsPort + "/000000000000/testSdkSqs");
    receiveMessageResult
        .getMessages()
        .forEach(message -> testing().runWithSpan("process child", () -> {}));

    testing()
        .waitAndAssertTraces(
            trace -> trace.hasSpansSatisfyingExactly(this::createQueueSpan),
            trace ->
                trace.hasSpansSatisfyingExactly(
                    this::publishSpan,
                    span -> processSpan(span, trace.getSpan(0), trace.getSpan(0)),
                    span ->
                        span.hasName("process child")
                            .hasParent(trace.getSpan(1))
                            .hasTotalAttributeCount(0)));
  }

  @Test
  void testAbandonedIteratorDoesNotParentNextProcessSpan() {
    String queueUrl = "http://localhost:" + sqsPort + "/000000000000/testSdkSqs";
    sqsClient.createQueue("testSdkSqs");

    sqsClient.sendMessage(new SendMessageRequest(queueUrl, "first"));
    ReceiveMessageResult firstResponse = sqsClient.receiveMessage(queueUrl);
    sqsClient.sendMessage(new SendMessageRequest(queueUrl, "second"));
    ReceiveMessageResult secondResponse = sqsClient.receiveMessage(queueUrl);

    Iterator<Message> firstIterator = firstResponse.getMessages().iterator();
    Iterator<Message> secondIterator = secondResponse.getMessages().iterator();
    assertThat(firstIterator.hasNext()).isTrue();
    firstIterator.next();
    assertThat(secondIterator.hasNext()).isTrue();
    secondIterator.next();
    assertThat(secondIterator.hasNext()).isFalse();
    assertThat(firstIterator.hasNext()).isFalse();

    testing()
        .waitAndAssertTraces(
            trace ->
                trace.hasSpansSatisfyingExactly(
                    span -> span.hasName("SQS.CreateQueue").hasNoParent()),
            trace ->
                trace.hasSpansSatisfyingExactly(
                    span -> span.hasName("send testSdkSqs").hasNoParent(),
                    span -> span.hasName("process testSdkSqs").hasParent(trace.getSpan(0))),
            trace ->
                trace.hasSpansSatisfyingExactly(
                    span -> span.hasName("send testSdkSqs").hasNoParent(),
                    span -> span.hasName("process testSdkSqs").hasParent(trace.getSpan(0))));

    SqsMetricsAssertions.assertProcessMetrics(testing(), sqsPort, 2);
  }

  @ParameterizedTest
  @ValueSource(strings = {"iterator", "forEach", "spliterator"})
  void testOnlyFirstIteratorTraversalProducesProcessSpan(String traversal) {
    String queueUrl = "http://localhost:" + sqsPort + "/000000000000/testSdkSqs";
    sqsClient.createQueue("testSdkSqs");
    sqsClient.sendMessage(new SendMessageRequest(queueUrl, "message"));
    List<Message> messages = sqsClient.receiveMessage(queueUrl).getMessages();
    boolean iteratorTraversal = !traversal.equals("spliterator");
    List<Consumer<TraceAssert>> assertions = new ArrayList<>();
    assertions.add(trace ->
        trace.hasSpansSatisfyingExactly(AbstractSqsSuppressReceiveSpansTest::createQueueRootSpan));
    if (!iteratorTraversal) {
      assertions.add(trace ->
          trace.hasSpansSatisfyingExactly(AbstractSqsSuppressReceiveSpansTest::publishRootSpan));
    }
    for (int attempt = 0; attempt < 2; attempt++) {
      String callbackName = "traversal " + attempt;
      String afterTraversalName = "after traversal " + attempt;
      switch (traversal) {
        case "iterator":
          for (Message ignored : messages) {
            testing().runWithSpan(callbackName, () -> {});
          }
          break;
        case "spliterator":
          messages
              .spliterator()
              .forEachRemaining(message -> testing().runWithSpan(callbackName, () -> {}));
          break;
        default:
          messages.forEach(message -> testing().runWithSpan(callbackName, () -> {}));
      }
      testing().runWithSpan(afterTraversalName, () -> {});
      if (iteratorTraversal && attempt == 0) {
        assertions.add(trace ->
            trace.hasSpansSatisfyingExactly(
                AbstractSqsSuppressReceiveSpansTest::publishRootSpan,
                span -> span.hasName("process testSdkSqs").hasParent(trace.getSpan(0)),
                span -> span.hasName(callbackName).hasParent(trace.getSpan(1))));
      } else {
        assertions.add(trace ->
            trace.hasSpansSatisfyingExactly(span -> span.hasName(callbackName).hasNoParent()));
      }
      assertions.add(trace ->
          trace.hasSpansSatisfyingExactly(span -> span.hasName(afterTraversalName).hasNoParent()));
    }
    testing().waitAndAssertTraces(assertions);
    if (iteratorTraversal) {
      SqsMetricsAssertions.assertProcessMetrics(testing(), sqsPort, 1);
    }
  }

  @Test
  void testUnusedFirstIteratorDisablesLaterSdkProcessing() {
    String queueUrl = "http://localhost:" + sqsPort + "/000000000000/testSdkSqs";
    sqsClient.createQueue("testSdkSqs");
    sqsClient.sendMessage(new SendMessageRequest(queueUrl, "message"));
    List<Message> messages = sqsClient.receiveMessage(queueUrl).getMessages();
    Iterator<Message> unused = messages.iterator();
    assertThat(unused).isNotNull();
    messages.forEach(message -> testing().runWithSpan("callback", () -> {}));
    testing()
        .waitAndAssertTraces(
            trace ->
                trace.hasSpansSatisfyingExactly(
                    AbstractSqsSuppressReceiveSpansTest::createQueueRootSpan),
            trace ->
                trace.hasSpansSatisfyingExactly(
                    AbstractSqsSuppressReceiveSpansTest::publishRootSpan),
            trace ->
                trace.hasSpansSatisfyingExactly(span -> span.hasName("callback").hasNoParent()));
  }

  @Test
  void testSublistTraversalDoesNotTraceOrDisableResponse() {
    String queueUrl = "http://localhost:" + sqsPort + "/000000000000/testSdkSqs";
    sqsClient.createQueue("testSdkSqs");
    sqsClient.sendMessage(new SendMessageRequest(queueUrl, "message"));
    List<Message> messages = sqsClient.receiveMessage(queueUrl).getMessages();
    messages.subList(0, 1).forEach(message -> testing().runWithSpan("sublist callback", () -> {}));
    messages
        .subList(0, 1)
        .spliterator()
        .forEachRemaining(
            message -> testing().runWithSpan("sublist spliterator callback", () -> {}));
    messages.forEach(message -> testing().runWithSpan("response callback", () -> {}));
    testing()
        .waitAndAssertTraces(
            trace ->
                trace.hasSpansSatisfyingExactly(
                    AbstractSqsSuppressReceiveSpansTest::createQueueRootSpan),
            trace ->
                trace.hasSpansSatisfyingExactly(
                    AbstractSqsSuppressReceiveSpansTest::publishRootSpan,
                    span -> span.hasName("process testSdkSqs").hasParent(trace.getSpan(0)),
                    span -> span.hasName("response callback").hasParent(trace.getSpan(1))),
            trace ->
                trace.hasSpansSatisfyingExactly(
                    span -> span.hasName("sublist callback").hasNoParent()),
            trace ->
                trace.hasSpansSatisfyingExactly(
                    span -> span.hasName("sublist spliterator callback").hasNoParent()));
    SqsMetricsAssertions.assertProcessMetrics(testing(), sqsPort, 1);
  }

  @Test
  void testNestedTraversalRestoresOuterProcessScope() {
    String queueUrl = "http://localhost:" + sqsPort + "/000000000000/testSdkSqs";
    sqsClient.createQueue("testSdkSqs");
    sqsClient.sendMessage(new SendMessageRequest(queueUrl, "outer"));
    ReceiveMessageResult outer = sqsClient.receiveMessage(queueUrl);
    sqsClient.sendMessage(new SendMessageRequest(queueUrl, "inner"));
    ReceiveMessageResult inner = sqsClient.receiveMessage(queueUrl);
    outer
        .getMessages()
        .forEach(message -> {
          testing().runWithSpan("before nested traversal", () -> {});
          inner.getMessages().forEach(nested -> testing().runWithSpan("nested callback", () -> {}));
          testing().runWithSpan("after nested traversal", () -> {});
        });
    testing().runWithSpan("after traversal", () -> {});
    testing()
        .waitAndAssertTraces(
            trace ->
                trace.hasSpansSatisfyingExactly(
                    AbstractSqsSuppressReceiveSpansTest::createQueueRootSpan),
            trace ->
                trace.hasSpansSatisfyingExactly(
                    AbstractSqsSuppressReceiveSpansTest::publishRootSpan,
                    span -> span.hasName("process testSdkSqs").hasParent(trace.getSpan(0)),
                    span -> span.hasName("before nested traversal").hasParent(trace.getSpan(1)),
                    span -> span.hasName("after nested traversal").hasParent(trace.getSpan(1))),
            trace ->
                trace.hasSpansSatisfyingExactly(
                    AbstractSqsSuppressReceiveSpansTest::publishRootSpan,
                    span -> span.hasName("process testSdkSqs").hasParent(trace.getSpan(0)),
                    span -> span.hasName("nested callback").hasParent(trace.getSpan(1))),
            trace ->
                trace.hasSpansSatisfyingExactly(
                    span -> span.hasName("after traversal").hasNoParent()));
    SqsMetricsAssertions.assertProcessMetrics(testing(), sqsPort, 2);
  }

  @Test
  void testSimpleSqsProducerConsumerServicesWithParentSpan() {
    sqsClient.createQueue("testSdkSqs");
    SendMessageRequest sendMessageRequest =
        new SendMessageRequest(
            "http://localhost:" + sqsPort + "/000000000000/testSdkSqs", "{\"type\": \"hello\"}");
    sqsClient.sendMessage(sendMessageRequest);

    testing()
        .runWithSpan(
            "parent",
            () -> {
              ReceiveMessageResult receiveMessageResult =
                  sqsClient.receiveMessage(
                      "http://localhost:" + sqsPort + "/000000000000/testSdkSqs");
              receiveMessageResult
                  .getMessages()
                  .forEach(message -> testing().runWithSpan("process child", () -> {}));
            });

    // with an ambient span the process span is parented to it rather than to the message creation
    // context, which puts it in the same trace as the ambient span

    AtomicReference<SpanData> publishSpan = new AtomicReference<>();

    testing()
        .waitAndAssertTraces(
            trace -> trace.hasSpansSatisfyingExactly(this::createQueueSpan),
            trace -> {
              List<Consumer<SpanDataAssert>> spanAsserts = new ArrayList<>();
              spanAsserts.add(span -> {
                publishSpan.set(trace.getSpan(0));
                publishSpan(span);
              });

              trace.hasSpansSatisfyingExactly(spanAsserts);
            },
            trace -> {
              List<Consumer<SpanDataAssert>> spanAsserts =
                  new ArrayList<>(
                      asList(
                          span -> span.hasName("parent").hasNoParent(),
                          /*
                           * This span represents HTTP "sending of receive message" operation. It's always single,
                           * while there can be multiple CONSUMER spans (one per consumed message).
                           * This one could be suppressed (by IF in TracingRequestHandler#beforeRequest but then
                           * HTTP instrumentation span would appear)
                           */
                          span -> receiveMessageSdkSpan(span, trace.getSpan(0))));
              spanAsserts.add(span -> processSpan(span, trace.getSpan(0), publishSpan.get()));
              spanAsserts.add(span ->
                  span.hasName("process child")
                      .hasParent(trace.getSpan(2))
                      .hasTotalAttributeCount(0));
              trace.hasSpansSatisfyingExactly(spanAsserts);
            });
  }

  private void createQueueSpan(SpanDataAssert span) {
    createQueueRootSpan(span);
    span.hasKind(SpanKind.CLIENT)
        .hasAttributesSatisfyingExactly(
            equalTo(stringKey("aws.agent"), experimental("java-aws-sdk")),
            equalTo(stringKey("aws.queue.name"), experimental("testSdkSqs")),
            satisfies(AWS_REQUEST_ID, AbstractSqsTracingTest::assertAwsRequestId),
            equalTo(RPC_SYSTEM, "aws-api"),
            equalTo(RPC_SERVICE, "AmazonSQS"),
            equalTo(RPC_METHOD, "CreateQueue"),
            equalTo(HTTP_REQUEST_METHOD, "POST"),
            equalTo(HTTP_RESPONSE_STATUS_CODE, 200),
            equalTo(URL_FULL, "http://localhost:" + sqsPort),
            equalTo(SERVER_ADDRESS, "localhost"),
            equalTo(SERVER_PORT, sqsPort),
            equalTo(NETWORK_PROTOCOL_VERSION, "1.1"));
  }

  private static void createQueueRootSpan(SpanDataAssert span) {
    span.hasName("SQS.CreateQueue").hasNoParent();
  }

  private void publishSpan(SpanDataAssert span) {
    publishRootSpan(span);
    span.hasKind(SpanKind.PRODUCER)
        .hasAttributesSatisfyingExactly(
            equalTo(stringKey("aws.agent"), experimental("java-aws-sdk")),
            equalTo(AWS_SQS_QUEUE_URL, "http://localhost:" + sqsPort + "/000000000000/testSdkSqs"),
            satisfies(AWS_REQUEST_ID, AbstractSqsTracingTest::assertAwsRequestId),
            equalTo(RPC_SYSTEM, "aws-api"),
            equalTo(RPC_SERVICE, "AmazonSQS"),
            equalTo(RPC_METHOD, "SendMessage"),
            equalTo(HTTP_REQUEST_METHOD, "POST"),
            equalTo(HTTP_RESPONSE_STATUS_CODE, 200),
            equalTo(URL_FULL, "http://localhost:" + sqsPort),
            equalTo(SERVER_ADDRESS, "localhost"),
            equalTo(SERVER_PORT, sqsPort),
            equalTo(stringKey("messaging.system.name"), "aws.sqs"),
            equalTo(MESSAGING_DESTINATION_NAME, "testSdkSqs"),
            equalTo(MESSAGING_OPERATION_NAME, "send"),
            equalTo(MESSAGING_OPERATION_TYPE, "send"),
            satisfies(MESSAGING_MESSAGE_ID, val -> val.isInstanceOf(String.class)),
            equalTo(NETWORK_PROTOCOL_VERSION, "1.1"));
  }

  private static void publishRootSpan(SpanDataAssert span) {
    span.hasName("send testSdkSqs").hasNoParent();
  }

  private void processSpan(SpanDataAssert span, SpanData parent, SpanData creationContext) {
    span.hasName("process testSdkSqs")
        .hasKind(SpanKind.CONSUMER)
        .hasParent(parent)
        .hasAttributesSatisfyingExactly(
            equalTo(stringKey("aws.agent"), experimental("java-aws-sdk")),
            equalTo(AWS_SQS_QUEUE_URL, "http://localhost:" + sqsPort + "/000000000000/testSdkSqs"),
            satisfies(AWS_REQUEST_ID, AbstractSqsTracingTest::assertAwsRequestId),
            equalTo(RPC_SYSTEM, "aws-api"),
            equalTo(RPC_SERVICE, "AmazonSQS"),
            equalTo(RPC_METHOD, "ReceiveMessage"),
            equalTo(HTTP_REQUEST_METHOD, "POST"),
            equalTo(HTTP_RESPONSE_STATUS_CODE, 200),
            equalTo(URL_FULL, "http://localhost:" + sqsPort),
            equalTo(SERVER_ADDRESS, "localhost"),
            equalTo(SERVER_PORT, sqsPort),
            equalTo(stringKey("messaging.system.name"), "aws.sqs"),
            equalTo(MESSAGING_DESTINATION_NAME, "testSdkSqs"),
            equalTo(MESSAGING_OPERATION_NAME, "process"),
            equalTo(MESSAGING_OPERATION_TYPE, "process"),
            satisfies(MESSAGING_MESSAGE_ID, val -> val.isInstanceOf(String.class)),
            equalTo(NETWORK_PROTOCOL_VERSION, "1.1"));

    // the creation context is linked even when it is also this span's parent
    span.hasLinksSatisfying(links ->
        assertThat(links)
            .singleElement()
            .satisfies(link ->
                assertThat(link.getSpanContext().getSpanId())
                    .isEqualTo(creationContext.getSpanId())));
  }

  private void receiveMessageSdkSpan(SpanDataAssert span, SpanData parent) {
    span.hasName("SQS.ReceiveMessage")
        .hasKind(SpanKind.CLIENT)
        .hasParent(parent)
        .hasAttributesSatisfyingExactly(
            equalTo(stringKey("aws.agent"), experimental("java-aws-sdk")),
            equalTo(AWS_SQS_QUEUE_URL, "http://localhost:" + sqsPort + "/000000000000/testSdkSqs"),
            satisfies(AWS_REQUEST_ID, AbstractSqsTracingTest::assertAwsRequestId),
            equalTo(RPC_SYSTEM, "aws-api"),
            equalTo(RPC_SERVICE, "AmazonSQS"),
            equalTo(RPC_METHOD, "ReceiveMessage"),
            equalTo(HTTP_REQUEST_METHOD, "POST"),
            equalTo(HTTP_RESPONSE_STATUS_CODE, 200),
            equalTo(URL_FULL, "http://localhost:" + sqsPort),
            equalTo(SERVER_ADDRESS, "localhost"),
            equalTo(SERVER_PORT, sqsPort),
            equalTo(NETWORK_PROTOCOL_VERSION, "1.1"));
  }

  @Test
  void testOnlyAddsAttributeNameOnceWhenRequestReused() {
    sqsClient.createQueue("testSdkSqs2");
    SendMessageRequest send =
        new SendMessageRequest(
            "http://localhost:" + sqsPort + "/000000000000/testSdkSqs2", "{\"type\": \"hello\"}");
    sqsClient.sendMessage(send);
    ReceiveMessageRequest receive =
        new ReceiveMessageRequest("http://localhost:" + sqsPort + "/000000000000/testSdkSqs2");
    sqsClient.receiveMessage(receive);
    sqsClient.sendMessage(send);
    sqsClient.receiveMessage(receive);
    assertThat(receive.getAttributeNames()).containsExactly("AWSTraceHeader");
  }
}
