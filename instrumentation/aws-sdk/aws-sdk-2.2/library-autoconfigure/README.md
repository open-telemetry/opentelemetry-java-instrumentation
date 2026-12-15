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

SQS message processing and Bedrock streamed reply telemetry also need a
[client wrapper](../library/README.md#wrap-sqs-and-asynchronous-bedrock-runtime-clients). Add the
[library](../library/README.md#add-these-dependencies-to-your-project) as a compile-time dependency
and wrap clients with `AwsSdkTelemetry.create(GlobalOpenTelemetry.get())`. Do not register another
tracing interceptor.

#### Capture Bedrock message content

Pass `-Dotel.instrumentation.genai.capture-message-content=true` to the JVM to capture prompts and
non-streaming replies. Enable content capture separately on the wrapper for streamed replies:

```java
AwsSdkTelemetry telemetry = AwsSdkTelemetry.builder(GlobalOpenTelemetry.get())
    .setGenaiCaptureMessageContent(true)
    .build();
BedrockRuntimeAsyncClient bedrockClient =
    telemetry.instrumentBedrockRuntimeClient(BedrockRuntimeAsyncClient.builder().build());
```

Enable capture only if the message content is safe to export.
