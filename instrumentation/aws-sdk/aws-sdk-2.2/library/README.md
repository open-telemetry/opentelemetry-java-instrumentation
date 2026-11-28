# AWS Java SDK v2 Instrumentation

Instrumentation for [AWS Java SDK v2](https://github.com/aws/aws-sdk-java-v2).

## Usage

To instrument all AWS SDK clients include the `opentelemetry-aws-sdk-2.2-autoconfigure` submodule in your classpath.

To register instrumentation only on a specific SDK client, register the interceptor when creating it.

```java
AwsSdkTelemetry telemetry = AwsSdkTelemetry.create(openTelemetry).build();
DynamoDbClient client = DynamoDbClient.builder()
  .overrideConfiguration(ClientOverrideConfiguration.builder()
    .addExecutionInterceptor(telemetry.createExecutionInterceptor()))
    .build())
  .build();
```

For SQS an additional step is needed

```java
SqsClientBuilder sqsClientBuilder = SqsClient.builder();
...
SqsClient sqsClient = telemetry.instrument(sqsClientBuilder.build());
```

```java
SqsAsyncClientBuilder sqsAsyncClientBuilder = SqsAsyncClient.builder();
...
SqsAsyncClient sqsAsyncClient = telemetry.instrument(sqsAsyncClientBuilder.build());
```

For the Bedrock Runtime async client, an additional step is also needed:

```java
BedrockRuntimeAsyncClientBuilder bedrockClientBuilder = BedrockRuntimeAsyncClient.builder();
...
BedrockRuntimeAsyncClient bedrockClient = telemetry.instrumentBedrockRuntimeClient(bedrockClientBuilder.build());
```

When using `opentelemetry-aws-sdk-2.2-autoconfigure`, wrap the async Bedrock client explicitly
with the autoconfigure entry point instead:

```java
import io.opentelemetry.instrumentation.awssdk.v2_2.autoconfigure.AwsSdkAutoconfigure;

BedrockRuntimeAsyncClient bedrockClient =
    AwsSdkAutoconfigure.instrumentBedrockRuntimeClient(
        BedrockRuntimeAsyncClient.builder().region(Region.US_EAST_1).build());
```

Autoconfigure registers the interceptor automatically, but does not transparently wrap async
clients. Do not add another tracing interceptor. The explicit wrapper and the autoconfigured
interceptor share `otel.instrumentation.genai.capture-message-content`, which defaults to `false`.
Set it to `true` before initializing instrumentation to include prompt and streamed reply content
in GenAI logs. Message content may contain sensitive information.

For manual instrumentation, configure content capture with
`AwsSdkTelemetry.builder(openTelemetry).setGenaiCaptureMessageContent(true).build()` and use that
same telemetry instance for the interceptor and wrapper. `AwsSdkTelemetry.create(openTelemetry)`
does not capture message content.

## Trace propagation

The AWS SDK v2 instrumentation injects the current context into the outbound HTTP request's
`X-Amzn-Trace-Id` header using the
[AWS Trace Header](https://docs.aws.amazon.com/xray/latest/devguide/xray-concepts.html#xray-concepts-tracingheader)
format. This is the format recognized by AWS managed services.

For SQS `SendMessageBatch` operations, when X-Ray
propagation is enabled, the instrumentation also writes each message creation context to that
entry's `AWSTraceHeader` message system attribute. This per-message carrier is separate from the
shared HTTP request header and does not consume one of the ten user message attributes. The X-Ray
propagation setting controls both carriers. On SDK versions that do not support per-entry message
system attributes, the configured messaging propagator can still inject each creation context into
user message attributes when the experimental option is enabled and attribute capacity permits.

Additionally, you can enable an experimental option to use the configured propagator to inject into
message attributes (see [parent README](../../README.md)). This currently supports the following AWS APIs:

- SQS.SendMessage
- SQS.SendMessageBatch
- SNS.Publish
  (SNS.PublishBatch is not supported at the moment because it is not available in the minimum SDK
  version targeted by the instrumentation)

Note that injection will only happen if, after injection, a maximum of 10 attributes is used to not
run over API limitations set by AWS.

If this does not fulfill your use case, perhaps because you are
using the same SDK with a different non-AWS managed service, let us know so we can provide
configuration for this behavior.

## Development

### Testing

Some tests use recorded API responses to run through instrumentation. By default, recordings
are used, but if needing to add new tests/recordings or update existing ones, run the tests with
the `RECORD_WITH_REAL_API` environment variable set. AWS credentials will need to be correctly
configured to work.
