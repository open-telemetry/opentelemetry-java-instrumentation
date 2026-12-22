# Settings for the AWS SDK instrumentation

For more information, see the respective public setters in the `AwsSdkTelemetryBuilder` classes:

- [SDK v1](./aws-sdk-1.11/library/src/main/java/io/opentelemetry/instrumentation/awssdk/v1_11/AwsSdkTelemetryBuilder.java)
- [SDK v2](./aws-sdk-2.2/library/src/main/java/io/opentelemetry/instrumentation/awssdk/v2_2/AwsSdkTelemetryBuilder.java)

| System property                                                          | Type    | Default | Description                                                                                                                           |
| ------------------------------------------------------------------------ | ------- | ------- | ------------------------------------------------------------------------------------------------------------------------------------- |
| `otel.instrumentation.aws-sdk.experimental-span-attributes`              | Boolean | `false` | Enable the capture of experimental span attributes.                                                                                   |
| `otel.instrumentation.aws-sdk.experimental-use-propagator-for-messaging` | Boolean | `false` | v2 only, inject into SNS/SQS attributes with configured propagator: See [v2 README](aws-sdk-2.2/library/README.md#trace-propagation). |
| `otel.instrumentation.aws-sdk.experimental-record-individual-http-error` | Boolean | `false` | v2 only, record errors returned by each individual HTTP request as events for the SDK span.                                           |
| `otel.instrumentation.aws-sdk.message-create-spans.enabled`              | Boolean | `true`  | Emit a create span for each eligible message of an SQS batch send. Overrides the common messaging setting.                            |
| `otel.instrumentation.common.messaging.message-create-spans.enabled`     | Boolean | `true`  | Default for batch-send message creation spans when an instrumentation-specific setting is not configured.                             |
| `otel.instrumentation.genai.capture-message-content`                     | Boolean | `false` | v2 only, record content of user and LLM messages when using Bedrock.                                                                  |

## SQS batch failures

If any entry in `SendMessageBatch` or `DeleteMessageBatch` fails, the span has status `ERROR`, even
when SQS returns HTTP 200. The span and operation duration use the first non-blank SQS error code,
or `_OTHER` if none is available. For a mixed send batch, `messaging.client.sent.messages` counts
every attempted message under the batch's error type, including the successful entries.
