# Autoconfigured Library Instrumentation for AWS SDK for Java version 2.2 and higher

Provides OpenTelemetry instrumentation for the [AWS SDK for Java v2](https://github.com/aws/aws-sdk-java-v2)
that registers itself with every client.

## Quickstart

### Add these dependencies to your project

Replace `OPENTELEMETRY_VERSION` with the [latest release](https://central.sonatype.com/artifact/io.opentelemetry.instrumentation/opentelemetry-aws-sdk-2.2-autoconfigure).

For Maven, add to your `pom.xml` dependencies:

```xml
<dependencies>
  <dependency>
    <groupId>io.opentelemetry.instrumentation</groupId>
    <artifactId>opentelemetry-aws-sdk-2.2-autoconfigure</artifactId>
    <version>OPENTELEMETRY_VERSION</version>
    <scope>runtime</scope>
  </dependency>
</dependencies>
```

For Gradle, add to your dependencies:

```kotlin
runtimeOnly("io.opentelemetry.instrumentation:opentelemetry-aws-sdk-2.2-autoconfigure:OPENTELEMETRY_VERSION")
```

### Usage

Register your SDK with `GlobalOpenTelemetry` before building any AWS SDK clients. The AWS SDK
loads the tracing execution interceptor automatically.
See the [AWS SDK instrumentation settings](../../README.md) for configuration.

The interceptor already emits GenAI telemetry for supported Bedrock requests without a wrapper.
Autoconfigure does not wrap SQS or asynchronous Bedrock Runtime clients. For SQS message processing
or Bedrock streaming reply telemetry, add the
[instrumentation library](../library/README.md#add-these-dependencies-to-your-project) as a compile-time
dependency. Create `AwsSdkTelemetry` with `AwsSdkTelemetry.create(GlobalOpenTelemetry.get())` and
[wrap the client after building it](../library/README.md#wrap-sqs-and-asynchronous-bedrock-runtime-clients).
Do not register another tracing interceptor.

#### Capture Bedrock message content

Message content is off by default. To capture prompts and non-streaming replies, set the JVM system
property `otel.instrumentation.genai.capture-message-content=true` before building any AWS SDK
clients.

To capture streamed replies, enable content capture on the wrapper as shown below. Enable both
settings to capture prompts and both kinds of replies.

```java
AwsSdkTelemetry telemetry = AwsSdkTelemetry.builder(GlobalOpenTelemetry.get())
    .setGenaiCaptureMessageContent(true)
    .build();
BedrockRuntimeAsyncClient bedrockClient =
    telemetry.instrumentBedrockRuntimeClient(BedrockRuntimeAsyncClient.builder().build());
```

Enable capture only if the message content is safe to export.
