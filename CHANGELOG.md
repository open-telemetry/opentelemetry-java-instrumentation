# Changelog

## Unreleased

### ⚠️ Breaking changes

- JARs published under `io.opentelemetry.instrumentation` use explicit Java module names instead
  of names derived from Gradle paths.
  Update affected `requires` directives and JPMS flags using the name reported by
  `jar --describe-module --file <jar>`. For example, the Micrometer library now uses
  `io.opentelemetry.instrumentation.micrometer.v1_5` instead of
  `io.opentelemetry.instrumentation.micrometer_1_5`.

- The Java agent JAR no longer declares `Automatic-Module-Name`. Use it with `-javaagent`,
  not on the module path.

- Rename `otel.instrumentation.finatra-2.9.enabled` to `otel.instrumentation.finatra-18.9.enabled`
  and update controller span filters to use the scope `io.opentelemetry.finatra-18.9`.

- Vaadin uses matched route templates instead of concrete view paths for `http.route` and HTTP
  server span names. UI events and requests without a known template retain the underlying
  servlet route when available.

- DynamoDB and RDS Data API database spans and AWS SDK v1 DynamoDB operation-duration metrics
  omit `server.port` for HTTPS port 443. Queries that filter on the default port should also
  match an absent `server.port` for these operations.

- Kafka client metric attribute keys derived from Kafka tags now use underscores instead of dashes,
  for example `client_id` and `node_id` replace `client-id` and `node-id`.

- The Java agent adds enabled baggage and selected resource attributes to Logback event MDC even
  when the application supplies a trace ID. Selected resource attributes also appear on events
  without captured context, such as manually constructed events read before logger dispatch.

- With baggage capture enabled, the Java agent adds baggage to Log4j 2.x events even when the
  application supplies a trace ID. In the legacy injector, this can replace existing `baggage.*`
  values on those events.

- The Java agent replaces `otel.instrumentation.log4j-context-data.add-baggage` with a baggage
  selector. To keep capturing all keys, set
  `otel.instrumentation.log4j-context-data.baggage.included=*`.

- For single-key Log4j 1.x MDC lookups, the Java agent no longer fills in missing span IDs or trace
  flags when the application supplies a trace ID. Without an application trace ID, a valid
  captured span supplies all three fields. Selected resource attributes override same-key
  application MDC values outside the correlation fields.

- The Java agent no longer fills in missing JBoss Log Manager MDC span IDs or trace flags when the
  application supplies a trace ID. Without an application trace ID, a valid captured span supplies
  all three fields, replacing any existing span ID or trace flags.

- Remove `setBaseTimeUnit(TimeUnit)` and `setPrometheusMode(boolean)` from the Micrometer registry
  builder. Use `Experimental.setBaseTimeUnit(builder, timeUnit)` and
  `Experimental.setPrometheusMode(builder, enabled)`.

- Remove the deprecated `OpenTelemetryMeterRegistryBuilder#setMicrometerHistogramGaugesEnabled(boolean)`.
  Use `Experimental#setMicrometerHistogramGaugesEnabled(OpenTelemetryMeterRegistryBuilder, boolean)`
  instead.

- The Java agent no longer captures GraphQL documents by default. Set
  `otel.instrumentation.graphql.capture-document=true` to enable capture.

- Rename GraphQL `otel.instrumentation.graphql.capture-query` to
  `otel.instrumentation.graphql.capture-document`.

- Rename `otel.instrumentation.common.user.name.enabled` and
  `otel.instrumentation.common.user.roles.enabled` to `otel.instrumentation.common.capture-user-name`
  and `otel.instrumentation.common.capture-user-roles`, respectively.

- Rename the Spring Boot starter setting `otel.instrumentation.common.thread-details.enabled` to
  `otel.spring-starter.capture-thread-attributes`. Use `true` to enable it; `on`, `yes`, and `1`
  no longer enable capture.

- Apache HttpAsyncClient instrumentation captures `network.peer.address` and
  `network.peer.port` from the actual connection, including for pipelined requests,
  and retains the last observed peer if a subsequent connection attempt fails.

- Restlet versions before 2.5.0 are no longer supported. Use `opentelemetry-restlet-2.5`
  and imports under `io.opentelemetry.instrumentation.restlet.v2_5`. Update telemetry filters
  to the `io.opentelemetry.restlet-2.5` scope. The
  `otel.instrumentation.restlet-1.1.enabled` and `otel.instrumentation.restlet-2.0.enabled`
  properties are removed; use `otel.instrumentation.restlet.enabled` to enable or disable the
  instrumentation.

- Pekko HTTP 2.x parsing-error spans now use the recognized HTTP method instead of `HTTP` as
  their name. Rejected requests can now be split across `http.server.request.duration` series
  by method, protocol version, and URL scheme.

- Default RPC duration histogram boundaries now follow semantic conventions 1.45.0.

- OSHI disk and network packet metrics now use `system.device.name` instead of `system.device`;
  memory metrics use `system.memory.state="available"` instead of `"free"`.

- Configured service mappings now emit `server.service.name` and `server.service.namespace`, and no longer emit `peer.service`, `service.peer.name`, or `service.peer.namespace`. Rename `otel.instrumentation.common.peer-service-mapping` to `otel.instrumentation.common.server-service-mapping`; in YAML, use `java.common.server_service_mapping` with `target` instead of `peer`.

- Rename `otel.instrumentation.grpc.{client,server}.request-metadata.{included,excluded}` to
  `otel.instrumentation.grpc.{client,server}.request-headers.{included,excluded}`.

- Captured gRPC request attributes now use `rpc.request.header.<key>` instead of
  `rpc.request.metadata.<key>`.

- Rename `messaging.system` to `messaging.system.name` (`aws_sqs` becomes `aws.sqs`) and adopt
  the system-specific attribute renames from
  [semantic-conventions #4250](https://github.com/open-telemetry/semantic-conventions/pull/4250).
  Experimental messaging attributes also lose the `messaging.` prefix (for example,
  `messaging.kafka.bootstrap.servers` becomes `kafka.bootstrap.servers`).

- AWS Lambda invocation spans now replace alias suffixes in `cloud.resource_id` with the resolved
  function version when available.

- AWS Lambda spans now use `faas.invocation.id` instead of `faas.invocation_id` for invocation IDs.

- RPC telemetry now uses only the conventions with schema version 1.45.0: `rpc.system.name`,
  fully qualified `rpc.method`, `rpc.status_code`, and `error.type`, with updated span names.
  RPC duration metrics use `rpc.client.call.duration` and `rpc.server.call.duration` in seconds.
  RPC opt-in/preview flags and `general.rpc.semconv` settings no longer select legacy or dual emission.

- HTTP client and server getters now determine `error.type`; their returned value, including `null`,
  is used as-is.

- Require R2DBC SPI 1.0 or later.

- Rename the Spark Java instrumentation selector from `spark-2.3` to `spark-2.4`.

- Rename `otel.instrumentation.rxjava-3.1.1.enabled` to `otel.instrumentation.rxjava-3.1.enabled`.
  In declarative YAML, replace `rxjava_3_1_1` with `rxjava_3_1` in the Java agent's instrumentation
  `enabled` or `disabled` list.

- In XXL-JOB enablement properties and telemetry scope names, replace `xxl-job-1.9.2` and
  `xxl-job-2.1.2` with `xxl-job-1.9`, and `xxl-job-2.3.0` with `xxl-job-2.3`.

- Spring Boot Java agent resource providers move from
  `io.opentelemetry.instrumentation.spring.resources` to
  `io.opentelemetry.javaagent.instrumentation.spring.boot.resources`. Update class names in
  `otel.java.enabled.resource.providers` and `otel.java.disabled.resource.providers`.

- Spring Rabbit 1.0 is no longer supported. Use the `spring-rabbit-1.1` selector; telemetry scope
  changes from `io.opentelemetry.spring-rabbit-1.0` to `io.opentelemetry.spring-rabbit-1.1`.

- `InstrumenterBuilder` no longer infers a schema URL from attribute extractors. Call
  `setSchemaUrl()` with the schema for the conventions defining the instrumenter's signals;
  otherwise its telemetry has no schema URL.

- Remove the Spring Boot starter-provided `ConfigProperties` bean in declarative mode.
  Read configuration through `ConfigProvider` and `DeclarativeConfigProperties` instead.

- `@WithSpan` and `@AddingSpanAttributes` no longer allow targeting constructors
  (which didn't work properly anyways).

- Kotlin suspend function `@WithSpan` instrumentation now uses only the
  `kotlinx-coroutines-annotations` selector and is disabled by default. Use
  `otel.instrumentation.kotlinx-coroutines-annotations.enabled=true` instead of the
  `kotlinx-coroutines`, `kotlinx-coroutines-1.0`,
  `kotlinx-coroutines-opentelemetry-instrumentation-annotations`, or
  `opentelemetry-instrumentation-annotations` selectors to control suspend function annotations.

- The Java agent no longer captures thread details by default. Set
  `otel.javaagent.capture-thread-attributes=true` to capture `thread.id` and `thread.name` on spans.

- Rename `otel.javaagent.add-thread-details` to `otel.javaagent.capture-thread-attributes`.

- GenAI message events from AWS Bedrock Runtime and OpenAI leave the body unset when no fields
  remain, instead of emitting an empty object.

- Process command resource attributes are now disabled by default. Set
  `otel.instrumentation.resources.experimental.process-command-attributes.enabled=true` to capture
  `process.command_args` and `process.command_line`.

- Declarative Java agent instrumentation selectors no longer accept dotted-version compatibility
  spellings. In `distribution.javaagent.instrumentation.enabled` and `.disabled`, replace
  selectors such as `reactor_3.1` with `reactor_3_1`.

- Java agent telemetry now uses the following instrumentation scopes. Update views, dashboards
  and filters matching the previous names:

  | Previous scope | Current scope |
  | --- | --- |
  | `io.opentelemetry.jaxrs-1.0` | `io.opentelemetry.jaxrs-annotations-1.0` |
  | `io.opentelemetry.jaxrs-2.0-annotations` | `io.opentelemetry.jaxrs-annotations-2.0` |
  | `io.opentelemetry.jaxrs-3.0-annotations` | `io.opentelemetry.jaxrs-annotations-3.0` |
  | `io.opentelemetry.jaxws-cxf-3.0` | `io.opentelemetry.jaxws-2.0-cxf-3.0` |
  | `io.opentelemetry.jaxws-metro-2.2` | `io.opentelemetry.jaxws-2.0-metro-2.2` |
  | `io.opentelemetry.mongo-3.7` | `io.opentelemetry.mongo-3.1` |
  | `io.opentelemetry.ratpack-1.7` | `io.opentelemetry.ratpack-1.4` |
  | `io.opentelemetry.tomcat-jdbc` | `io.opentelemetry.tomcat-jdbc-8.5` |

- Couchbase Java SDK 3.1 and 3.2+ spans now use the agent-owned scope names instead of
  `com.couchbase.client.jvm`. SDK 3.1 uses `io.opentelemetry.couchbase-3.1`; SDK 3.2+ uses
  `io.opentelemetry.couchbase-3.2`.

- Java agent instrumentation selectors now always use the versioned component name first,
  followed by supported role, versionless and umbrella selectors. When several selectors are
  configured, the first matching selector determines enablement. For example,
  `otel.instrumentation.lettuce-5.0.enabled` takes precedence over
  `otel.instrumentation.lettuce.enabled`.

- Remove `otel.instrumentation.rmi-context-propagation.enabled` and its declarative equivalent.
  There is no propagation-only switch. `otel.instrumentation.rmi.enabled=false` disables
  Java RMI instrumentation, including context propagation and client and server telemetry.

- Remove legacy Java agent selectors and implementation-only aliases from
  `otel.instrumentation.<name>.enabled`. Use the component selectors below. Where only a shared
  selector is listed, there is no implementation-only replacement; the shared selector controls
  the component as a whole.

  | Removed selectors | Replacement selectors |
  | --- | --- |
  | `akka-actor-2.3-core`, `akka-actor-fork-join`, `akka-actor-fork-join-2.5`, `akka-actor-forkjoin`, `akka-actor-forkjoin-2.5` | `akka-actor-2.3` |
  | `akka-http-server-route` | `akka-http-10.0` |
  | `annotations` | `opentelemetry-instrumentation-annotations` |
  | `armeria-1.14` | `armeria-grpc-1.14` for gRPC; `armeria` for the component |
  | `aws-lambda-core`, `aws-lambda-events` | `aws-lambda-core-1.0`, `aws-lambda-events-2.2`, respectively |
  | `aws-sdk-1.11-core` | `aws-sdk-1.11` |
  | `aws-sdk-1.11-sqs` | `aws-sdk-sqs` |
  | `aws-sdk-2.2-core` | `aws-sdk-2.2` |
  | `aws-sdk-2.2-bedrock-runtime` | `aws-sdk-bedrock-runtime` |
  | `aws-sdk-2.2-lambda` | `aws-sdk-lambda` |
  | `aws-sdk-2.2-sns` | `aws-sdk-sns` |
  | `aws-sdk-2.2-sqs` | `aws-sdk-sqs` |
  | `axis2`, `axis2-1.6` | `jaxws-2.0-axis2-1.6` |
  | `camel-sjms` | `camel-jms` |
  | `clickhouse` | `clickhouse-client` |
  | `clickhouse-client-v1`, `clickhouse-client-v2` | `clickhouse-client-v1-0.5`, `clickhouse-client-v2-0.8`, respectively, or `clickhouse-client` for both |
  | `couchbase-2.0-core`, `couchbase-2.0-network`, `couchbase-network-2.0`, `couchbase-2.6` | `couchbase-2.0` |
  | `couchbase-3.1.6` | `couchbase-3.1` |
  | `couchbase-3.2-core`, `couchbase-3.4`, `couchbase-3.4.3-protostellar` | `couchbase-3.2` |
  | `cxf` | `jaxrs-cxf` and/or `jaxws-cxf` |
  | `cxf-3.2` | `jaxrs-2.0-cxf-3.2` |
  | `hibernate-reactive-mutiny`, `hibernate-reactive-stage` | `hibernate-reactive-1.0` |
  | `jaxrs-1.0` | `jaxrs-1.0-annotations` |
  | `jaxrs-2.0` | `jaxrs-2.0-annotations`, `jaxrs-2.0-cxf-3.2`, `jaxrs-2.0-jersey-2.0`, `jaxrs-2.0-resteasy-3.0`, `jaxrs-2.0-resteasy-3.1`, as needed |
  | `jaxrs-3.0` | `jaxrs-3.0-annotations`, `jaxrs-3.0-jersey-3.0`, `jaxrs-3.0-resteasy-6.0`, as needed |
  | `jaxws-cxf-3.0`, `jaxws-metro-2.2` | `jaxws-2.0-cxf-3.0`, `jaxws-2.0-metro-2.2`, respectively |
  | `jedis-2.0-core`, `jedis-2.3-cluster` | `jedis-2.0` |
  | `jersey`, `jersey-2.0`, `jersey-3.0` | `jaxrs-jersey`, `jaxrs-2.0-jersey-2.0`, `jaxrs-3.0-jersey-3.0`, respectively |
  | `kotlinx-coroutines-1.0-core`, `kotlinx-coroutines-flow`, `kotlinx-coroutines-flow-1.3` | `kotlinx-coroutines-1.0` |
  | `ktor-client-2.0`, `ktor-server-2.0` | `ktor-2.0` |
  | `ktor-client-3.0`, `ktor-server-3.0` | `ktor-3.0` |
  | `metro` | `jaxws-metro` |
  | `mongo-3.1-client-options`, `mongo-3.7` | `mongo-3.1` |
  | `mongo-async` | `mongo-async-3.3` or `mongo` |
  | `openai` | `openai-java` |
  | `opentelemetry-api-incubator-<version>` | `opentelemetry-api-<version>` or `opentelemetry-api-incubator` |
  | `pekko-http-server-route`, `tapir-pekko-http-server`, `tapir-pekko-http-server-route` | `pekko-http-1.0` |
  | `quarkus`, `quarkus-resteasy-reactive-3.0` | `quarkus-resteasy-reactive-1.11` |
  | `ratpack-1.4-core`, `ratpack-1.7` | `ratpack-1.4` |
  | `reactor-3.1-core`, `reactor-3.4`, `reactor-context-propagation-operator` | `reactor-3.1` |
  | `resteasy`, `resteasy-3.0`, `resteasy-3.1`, `resteasy-6.0` | `jaxrs-resteasy`, `jaxrs-2.0-resteasy-3.0`, `jaxrs-2.0-resteasy-3.1`, `jaxrs-3.0-resteasy-6.0`, respectively |
  | `spring-integration-core-4.1`, `spring-integration-amqp-4.1` | `spring-integration-4.1` |
  | `spring-security-config-servlet`, `spring-security-config-servlet-6.0`, `spring-security-config-webflux`, `spring-security-config-webflux-6.0` | `spring-security-config-6.0` |
  | `twitter-util-core` | `finagle-http-23.11` |
  | `vertx-redis-client-4.0-core`, `vertx-redis-client-4.4.5` | `vertx-redis-client-4.0` |

  The `jaxrs` umbrella no longer enables JAX-RS annotation instrumentation; use
  `jaxrs-annotations` for that default-off feature. The `jaxws` umbrella no longer enables the
  JWS annotation module; use `jaxws-jws-api`. The `reactor-netty` selector no longer controls
  the server integration in Spring WebFlux; use `reactor-netty-server` or `spring-webflux-server`.

- Couchbase 2.x SQL queries now use the shared SQL attribute extractor and no longer emit
  `db.operation.name`. SQL query attributes and span names are derived from the raw query text.
  Disabling query sanitization now affects only `db.query.text`: `db.query.summary` and
  query-derived span names are still produced, matching other SQL instrumentations. This applies
  to `otel.instrumentation.couchbase.query-sanitization.enabled=false`, including when inherited
  from the common database setting.

- Remove bundled support for the contrib `otel.traces.sampler=linksbased_parentbased_always_on` and
  declarative `rule_based_routing` samplers. The links-based sampler has no replacement. For
  compatible rule-based policies, consider the SDK incubator declarative `composite/development`
  `rule_based` sampler; its rules use case-sensitive exact/wildcard matching and per-rule samplers,
  and unmatched spans are dropped. This differs from the contrib sampler's regex, action, and
  fallback behavior.

- The Java agent now instruments Lettuce 5.1 and later with the Lettuce 5.0 integration, changing
  the instrumentation scope from `io.opentelemetry.lettuce-5.1` to
  `io.opentelemetry.lettuce-5.0`. The Java agent no longer emits command-encoding events, and
  `otel.instrumentation.lettuce.experimental.command-encoding-events.enabled` is no longer
  supported. Replace the removed `otel.instrumentation.lettuce-5.1.enabled` selector with
  `otel.instrumentation.lettuce.enabled` to enable or disable Lettuce instrumentation.

- OpenTelemetry API bridges remain enabled when
  `otel.instrumentation.common.default-enabled=false`. Disable them explicitly with
  `otel.instrumentation.opentelemetry-api.enabled=false`.

- The Java agent no longer instruments Jedis 1.x.

- Remove deprecated Java agent enablement aliases. In `otel.instrumentation.<name>.enabled`,
  replace `liberty-dispatcher` with `liberty-dispatcher-20.0`, `scala-fork-join` with
  `scala-forkjoin`, and `scala-fork-join-2.8` with `scala-forkjoin-2.8`.
  The removed `azure-core-1.36-context` and `azure-core-1.53-context` aliases have no context-only
  replacement; `azure-core-1.36` and `azure-core-1.53` each control both SDK and context instrumentation.

- Removed `otel.instrumentation.couchbase.experimental-span-attributes`. Use `otel.instrumentation.couchbase.emit-experimental-telemetry=true` to enable experimental span attributes for Couchbase 2.x and 3.x. For Couchbase 3.x, this also enables the Couchbase Java SDK's internal `request_encoding` and `dispatch_to_server` spans.

- Couchbase 3.x operation spans now use the `CLIENT` span kind. Couchbase 3.0 and legacy-bridge 3.1 spans now use the `io.opentelemetry.couchbase-3.0` and `io.opentelemetry.couchbase-3.1` instrumentation scopes, respectively.

- The Java agent no longer bundles the deprecated Zipkin exporter, and the dedicated Spring Boot Zipkin
  starter has been removed.

- Hibernate, Hystrix, and Twilio agent instrumentations are now disabled by default. Enable them with
  `otel.instrumentation.hibernate.enabled=true`, `otel.instrumentation.hystrix.enabled=true`, and
  `otel.instrumentation.twilio.enabled=true`, respectively.

- JMX metric collection now always uses instrumentation selectors, including
  `otel.instrumentation.jmx.enabled` and `otel.instrumentation.common.default-enabled`.
  The deprecated `otel.jmx.enabled` and `otel.jmx.target.system` settings are removed.
  For declarative configuration, use `distribution.javaagent.instrumentation.enabled` /
  `distribution.javaagent.instrumentation.disabled` selectors instead of `java.jmx.enabled`.
  Stable bundled metrics are collected automatically except JVM rules, which overlap with runtime
  telemetry. Use `otel.jmx.metrics.experimental.included` to opt in to unstable metrics by name.

- Runtime telemetry metrics and package-emitter events now always use the
  `io.opentelemetry.runtime-telemetry` instrumentation scope. Update views, dashboards, and filters
  that match `io.opentelemetry.runtime-telemetry-java8` or
  `io.opentelemetry.runtime-telemetry-java17`.

- JMX `jvm.gc.duration` metrics always include `jvm.gc.cause`. Remove
  `otel.instrumentation.runtime-telemetry.capture-gc-cause`; GC cause is no longer configurable.

- Remove the deprecated runtime telemetry configuration properties and their declarative forms.
  - Replace `otel.instrumentation.runtime-telemetry.emit-experimental-telemetry` with
    `otel.instrumentation.runtime-telemetry.emit-experimental-metrics`.
  - Replace `otel.instrumentation.runtime-telemetry.package-emitter.*` with
    `otel.instrumentation.runtime-telemetry.experimental.package-emitter.*`.
  - Replace `otel.instrumentation.runtime-telemetry-java17.enabled` with
    `otel.instrumentation.runtime-telemetry.emit-experimental-jfr-metrics`.
  - Replace `otel.instrumentation.runtime-telemetry-java17.enable-all=true` with
    `otel.instrumentation.runtime-telemetry.experimental.jfr-metrics.included=*`.
  - Replace `otel.instrumentation.runtime-telemetry.experimental.prefer-jfr` with explicit metric
    selections in `otel.instrumentation.runtime-telemetry.experimental.jfr-metrics.included`.

- Remove the legacy JFR metric name `jvm.cpu.limit`. Use `jvm.cpu.count` instead.

- Remove the retired flat settings `otel.instrumentation.common.db-statement-sanitizer.enabled`
  and `otel.instrumentation.<module>.statement-sanitizer.enabled`; use
  `otel.instrumentation.common.db.query-sanitization.enabled` and
  `otel.instrumentation.<module>.query-sanitization.enabled` instead.
  In YAML, replace `java.common.database.sqlcommenter/development.enabled` with
  `java.common.db.sqlcommenter/development.enabled`.

- Apache Wicket now uses the matched mount template for `http.route` and the HTTP server span name
  for mounted pages and resources. Unmounted resources use the resource reference class name instead
  of the servlet wildcard route.

- The Java agent, Spring Boot setup, and standalone appenders now capture structured log attributes from Log4j
  `MapMessage` entries, SLF4J key-value pairs, Logback Logstash markers, and Logstash structured
  arguments by default. Replace the former flat settings for Log4j MapMessage
  (`otel.instrumentation.log4j-appender.experimental.capture-map-message-attributes`), Logback
  key/value pairs (`otel.instrumentation.logback-appender.experimental.capture-key-value-pair-attributes`),
  Logstash markers (`otel.instrumentation.logback-appender.experimental.capture-logstash-marker-attributes`),
  and structured arguments
  (`otel.instrumentation.logback-appender.experimental.capture-logstash-structured-arguments`) with
  the common `otel.instrumentation.common.logging.structured-attributes.included` and
  `otel.instrumentation.common.logging.structured-attributes.excluded` selectors. Exclusions take
  precedence, and `*` excludes all structured attributes. The source-specific
  `.included` and `.excluded` selectors
  (`otel.instrumentation.log4j-appender.experimental.map-message-attributes.*`,
  `otel.instrumentation.logback-appender.experimental.key-value-pair-attributes.*`,
  `otel.instrumentation.logback-appender.experimental.logstash-marker-attributes.*`, and
  `otel.instrumentation.logback-appender.experimental.logstash-structured-argument-attributes.*`)
  were removed and are now ignored, so migrate them to the common selectors to keep filtering.
  The common properties apply to the Java agent and Spring Boot's Logback integration.
  Standalone appenders, including Log4j under Spring Boot, use
  `structuredAttributesIncluded` and `structuredAttributesExcluded` in XML, or
  `setStructuredAttributes(IncludeExclude)` programmatically.
  Log4j `MapMessage` keys are emitted as their original log attribute names.

- Micrometer timers and distribution summaries no longer emit separate `.max` gauge metrics; use the
  maximum from their histogram instead. Custom meter statistic suffixes are appended after the base
  name passes through the naming convention (for example, Prometheus mode changes
  `my.meter.count.bytes` to `my.meter.bytes.count`). Remove the deprecated
  `otel.instrumentation.micrometer.histogram-gauges.enabled` setting and use
  `otel.instrumentation.micrometer.experimental.histogram-gauges.enabled`.

- Servlet principal and Spring Security identity capture now emit `user.name` and string-array
  `user.roles` instead of `enduser.id` and comma-separated `enduser.role`. Replace
  `otel.instrumentation.common.enduser.id.enabled` and
  `otel.instrumentation.common.enduser.role.enabled` with
  `otel.instrumentation.common.user.name.enabled` and
  `otel.instrumentation.common.user.roles.enabled`. Replace
  `otel.instrumentation.spring-security.enduser.role.granted-authority-prefix` with
  `otel.instrumentation.spring-security.user.roles.granted-authority-prefix`.
  The `otel.instrumentation.common.enduser.scope.enabled` setting and `enduser.scope` capture are
  removed.

- The standalone Log4j appender no longer reconstructs context from trace ID, span ID, and
  trace flags. For asynchronous logging, configure
  `log4j2.ContextDataInjector=io.opentelemetry.instrumentation.log4j.appender.v2_17.OpenTelemetryAppenderContextDataInjector`
  to carry the full OpenTelemetry context.
  The appender no longer brings in
  `io.opentelemetry.instrumentation:opentelemetry-log4j-context-data-2.17-autoconfigure`
  transitively; add it separately if Log4j layouts need trace or span IDs.
  Replace `otel.instrumentation.common.logging.trace-id`, `.span-id`, and
  `.trace-flags` with `.trace-id-key`, `.span-id-key`, and `.trace-flags-key`,
  respectively.

- Remove `otel.instrumentation.grpc.capture-metadata.client.request` and
  `otel.instrumentation.grpc.capture-metadata.server.request`.
  Use `otel.instrumentation.grpc.client.request-headers.included` and
  `otel.instrumentation.grpc.server.request-headers.included`.

- Captured messaging header attribute keys now preserve dashes unconditionally; for example,
  `messaging.header.Test_Message_Id` is now `messaging.header.Test-Message-Id`.
  The deprecated `otel.instrumentation.messaging.experimental.headers.included` and
  `otel.instrumentation.messaging.experimental.headers.excluded` settings are no longer supported;
  use `otel.instrumentation.common.messaging.headers.included` / `.excluded` instead.
  To replace the removed `otel.instrumentation.messaging.experimental.capture-headers` allowlist,
  move its header names to `otel.instrumentation.common.messaging.headers.included`.
  `otel.instrumentation.messaging.experimental.receive-telemetry.enabled` is also no longer
  supported; use `otel.instrumentation.common.messaging.experimental.receive-telemetry.enabled`.

- Disable native Kafka client metrics by default. Enable them with
  `otel.instrumentation.kafka-clients-metrics.enabled=true`.
  The `kafka`, `kafka-clients`, `kafka-clients-0.11`, and `kafka-clients-metrics-0.11`
  selectors no longer enable native metrics.

- OSHI system metrics use schema version 1.44.0 and scope `io.opentelemetry.oshi-5.0`.
  Update `system.network.packets` to `system.network.packet.count`, plural count units to
  `{packet}`, `{error}`, and `{operation}`. Replace memory `state` with `system.memory.state`;
  for network I/O and errors, replace `device` and `direction` with `network.interface.name`
  and `network.io.direction`. Packet counts use `system.device` and `network.io.direction`;
  disk metrics use `system.device` and `disk.io.direction`.
  Remove `otel.instrumentation.oshi.experimental-metrics.enabled`; OSHI no longer emits `runtime.java.memory`
  or `runtime.java.cpu_time`. `jvm.memory.used` measures JVM pools, not process RSS or virtual
  memory, and `jvm.cpu.time` does not split user/system CPU time.

- Remove the deprecated GraphQL configuration properties
  `otel.instrumentation.graphql.add-operation-name-to-span-name.enabled` and
  `otel.instrumentation.graphql.query-sanitizer.enabled`. Use
  `otel.instrumentation.graphql.operation-name-in-span-name.enabled` and
  `otel.instrumentation.graphql.query-sanitization.enabled`, respectively.

- The Java agent and standalone libraries now use the existing v1.43.0 messaging implementation.

- Remove support for the deprecated controller and view telemetry aliases. Replace
  `otel.instrumentation.common.experimental.controller-telemetry.enabled` and
  `otel.instrumentation.common.experimental.view-telemetry.enabled` with
  `otel.instrumentation.common.controller-telemetry.enabled` and
  `otel.instrumentation.common.view-telemetry.enabled`.

- Emit only stable source code attributes: `code.function.name` replaces `code.namespace` and
  `code.function`, and log records use `code.file.path` and `code.line.number` instead of
  `code.filepath` and `code.lineno`. The `code` and `code/dup` opt-ins and
  `general.code.semconv` declarative settings no longer select legacy emission.

- Change the Java agent's `telemetry.distro.name` resource attribute from
  `opentelemetry-java-instrumentation` to `opentelemetry-javaagent`.

- Database telemetry now uses schema version 1.44.0.
  Update telemetry queries and dashboards for `db.system.name`, `db.namespace`, `db.query.text`,
  `db.operation.name`, and `db.collection.name` instead of their legacy keys, and for stable system
  values such as `microsoft.sql_server`, `oracle.db`, and `h2database`. Database span names use query
  summaries or stable operation/target fallbacks rather than legacy database-prefixed names.
  Instrumentations using the shared database client metrics now emit `db.client.operation.duration`
  in seconds by default. Pool metrics use `db.client.connection.*` rather than
  `db.client.connections.*`, including `count` instead of `usage` and `limit` instead of `max`,
  singular count units such as `{connection}`, and seconds instead of milliseconds for durations.
  Pool attributes use `db.client.connection.pool.name` and `db.client.connection.state`; unnamed
  pools use stable database-derived names, and DBCP retains the first registered pool name.

- JDBC `db.namespace` and `server.address` preserve the case of database names, schema names, and
  server endpoints from connection URLs. Update filters that assumed lowercase values, including
  filters on `db.client.connection.pool.name` when the name is derived from a namespace or endpoint.

- Servlet request parameter attribute keys now preserve the original parameter-name casing, and
  trace/span request attributes are disabled by default. Re-enable the latter with
  `otel.instrumentation.servlet.experimental.trace-id-request-attribute.enabled=true`.

- Elasticsearch and OpenSearch now always capture search query bodies. The
  `otel.instrumentation.elasticsearch.capture-search-query` and
  `otel.instrumentation.opensearch.capture-search-query` properties are no longer supported and
  have no replacement. If you relied on capture being off, verify that the effective
  `query-sanitization.enabled` is `true` before upgrading, including any per-instrumentation
  override of the common DB setting. Sanitization masks literals but does not prevent capture.

- The experimental Kafka broker JMX metrics now start with the JMX domain of their MBean, use
  singular count units (for example `{message}` instead of `{messages}`), and report durations in
  seconds. Update dashboards and alerts that use the old names:
  - `kafka.network.io`, `kafka.purgatory.size`, `kafka.partition.count` and
    `kafka.lag.max` are prefixed with `kafka.server.`.
  - `kafka.message.count` becomes `kafka.server.messages`.
  - `kafka.request.count` becomes `kafka.server.requests`.
  - `kafka.request.failed` becomes `kafka.server.failed_requests`.
  - `kafka.isr.operation.count` becomes `kafka.server.isr.operations`.
  - `kafka.partition.underReplicated` becomes `kafka.server.partition.under_replicated`.
  - `kafka.partition.offline` becomes `kafka.controller.partition.offline`, and
    `kafka.leaderElection.count` and `kafka.leaderElection.unclean.count` become
    `kafka.controller.leader_elections` and `kafka.controller.unclean_leader_elections`.
  - `kafka.request.queue` becomes `kafka.network.request.queue`.
  - `kafka.request.time.total` becomes `kafka.network.requests`: it reported a request count,
    not a time. `kafka.request.time.50p` and `kafka.request.time.99p` become
    `kafka.network.request.duration.p50` and `kafka.network.request.duration.p99`, in seconds
    instead of milliseconds.
  - `kafka.logs.flush.Count` becomes `kafka.log.flushes`, and `kafka.logs.flush.time.50p` and
    `kafka.logs.flush.time.99p` become `kafka.log.flush.duration.p50` and
    `kafka.log.flush.duration.p99`, in seconds instead of milliseconds.
  - The attributes `type`, `direction` and `operation` become `kafka.request.type`,
    `network.io.direction` (`in` and `out` become `receive` and `transmit`) and
    `kafka.server.isr.operation`. Request type values are now lowercase.
  - `kafka.server.messages`, `kafka.server.requests`, `kafka.server.failed_requests` and
    `kafka.server.network.io` now have a `kafka.topic.name` attribute instead of a broker-wide value.
  - `kafka.server.isr.operations` is now a counter instead of an updowncounter.

- The `host.arch` resource attribute now uses the semantic convention values instead of the raw
  `os.arch` value: `aarch64` becomes `arm64`, `x86_64` becomes `amd64`, `i386` becomes `x86`,
  `arm` becomes `arm32`, `ppc` becomes `ppc32`, and `ppc64le` becomes `ppc64`.

- The Java agent and Spring Boot starter now detect `host.id` by default. If you use declarative
  YAML, the `host` detector is still opt-in.

  Remove `otel.resource.providers.host-id.enabled`; it no longer has any effect.
  In the `otel.java.enabled.resource.providers` and `otel.java.disabled.resource.providers`
  properties, replace
  `io.opentelemetry.instrumentation.resources.HostIdResourceProvider` with
  `io.opentelemetry.instrumentation.resources.HostResourceProvider`. Disabling that provider also
  stops local `host.name` and `host.arch` detection. To omit only `host.id` from telemetry, add it
  to `otel.resource.disabled.keys`. This does not stop local ID detection.
  To override the locally detected `host.id`, give your custom resource provider an `order()`
  greater than `-1`.

- MongoDB spans in the Java agent and Spring Boot starter capture query text only when opted in.
  Set `otel.instrumentation.mongo.capture-query-text=true` to enable capture.

### ⚠️ Breaking changes to non-stable APIs and experimental telemetry

- Java agent support JARs published under `io.opentelemetry.javaagent` or
  `io.opentelemetry.javaagent.instrumentation` no longer declare `Automatic-Module-Name`.
  This includes `opentelemetry-testing-common`. If a JAR can be used as an automatic module,
  JPMS derives its name from the filename. Use `jar --describe-module --file <jar>` to check.

- Rename the JMX Maven artifacts `opentelemetry-jmx-metrics` and
  `opentelemetry-javaagent-jmx-metrics` to `opentelemetry-jmx` and `opentelemetry-javaagent-jmx`,
  respectively. The Maven group IDs and Java packages are unchanged.
- OpenAI Chat Completions and Responses, Spring AI chat, and AWS Bedrock inference emit
  `gen_ai.client.inference.exception` instead of `gen_ai.client.operation.exception` in exception
  log mode. Match both names during a rolling upgrade. OpenAI embeddings, recognized Bedrock
  embedding models, Cohere Rerank 3.5 on Bedrock, and Bedrock `InvokeModel` and
  `InvokeModelWithResponseStream` requests that hide the model ID, such as provisioned model ARNs,
  still use `gen_ai.client.operation.exception`.
- For recognized AWS Bedrock embedding models, span names now start with `embeddings` and metrics use
  `gen_ai.operation.name=embeddings`, even when exception logging is off. Update trace and metric
  filters that matched `text_completion` for Titan Embed or `chat` for other embedding models.
- Move `DeclarativeConfigBridge` and `DeclarativeConfigDurationUtil` from
  `io.opentelemetry.instrumentation.config.bridge` to
  `io.opentelemetry.instrumentation.declarativeconfig.bridge`.
- Update imports from `io.opentelemetry.instrumentation.api.annotation.support` to
  `io.opentelemetry.instrumentation.annotations.support`, including the `async` subpackage.
- AWS Bedrock `InvokeModel` and `InvokeModelWithResponseStream` use Bedrock-reported token counts
  for Cohere Command and Mistral models. Token usage is absent when Bedrock does not report it.
  Update queries and alerts to treat missing token usage as unknown, not zero.
- SOFA RPC's `OpenTelemetryClientFilter` and `OpenTelemetryServerFilter` move from
  `io.opentelemetry.instrumentation.sofarpc.v5_4` to
  `io.opentelemetry.instrumentation.sofarpc.v5_4.autoconfigure`. Automatic filter discovery is
  unchanged.
- Rename `NatsTelemetry.configure(Options.Builder)` to `NatsTelemetry.instrument(Options.Builder)`.
- Vert.x Redis telemetry now preserves command casing in span names, operation names, and query
  text. Built-in commands use lowercase, for example `get` instead of `GET`.
- Rename experimental Apache ShenYu span attributes from `apache-shenyu.meta.*` to
  `shenyu.metadata.*`, replacing hyphens in attribute suffixes with underscores.
- Kubernetes client experimental span attributes now use `kubernetes_client.object.namespace` and
  `kubernetes_client.object.name` instead of `kubernetes-client.namespace` and
  `kubernetes-client.name`.
- Remove the standalone `opentelemetry-rxjava-3.0` artifact. For RxJava 3.0.0 through 3.1.0, remove
  the dependency and manual `TracingAssembly` setup and use the Java agent. To keep standalone
  instrumentation, upgrade to RxJava 3.1.1 or later, use `opentelemetry-rxjava-3.1`, and import
  `TracingAssembly` from `io.opentelemetry.instrumentation.rxjava.v3_1`.
- Rename `opentelemetry-rxjava-3.1.1` to `opentelemetry-rxjava-3.1` and move its public API to
  `io.opentelemetry.instrumentation.rxjava.v3_1`.
- Stop publishing `io.opentelemetry.instrumentation:opentelemetry-rxjava-1.0`. There is no
  standalone replacement. Java agent instrumentation for Couchbase 2 and Hystrix is unchanged.
- The standalone Logback MDC appender adds enabled baggage even when the application supplies a
  trace ID. Baggage can replace same-key values in event MDC.
- The standalone Log4j 2.17+ context data provider now supplies enabled baggage even when the
  application supplies a trace ID.
- The standalone Log4j 2.17+ context data provider also replaces
  `otel.instrumentation.log4j-context-data.add-baggage` with a baggage selector. To keep capturing
  all keys, set `otel.instrumentation.log4j-context-data.baggage.included=*`.
- Remove deprecated `otel.instrumentation.{log4j-appender,logback-appender}.experimental.capture-mdc-attributes`
  in favor of `otel.instrumentation.{log4j-appender,logback-appender}.experimental.mdc-attributes.included`.
  Remove deprecated `otel.instrumentation.logback-appender.experimental.capture-logger-context-attributes`
  in favor of `otel.instrumentation.logback-appender.experimental.logger-context-attributes.included`;
  replace `true` with `*`. In declarative YAML, replace `java.{log4j_appender,logback_appender}.capture_mdc_attributes/development`
  with `mdc_attributes/development.included` and `java.logback_appender.capture_logger_context_attributes/development`
  with `logger_context_attributes/development.included` under the same module. The replacement MDC
  selectors interpret `*` and `?` as glob wildcards, whereas the old setting matched them literally
  except for a lone `*`; literal patterns containing these characters cannot be expressed.
  In the Spring Boot starter, replace `capture-logger-context-attributes=false` with
  `logger-context-attributes.excluded=*` to continue overriding logger context capture configured
  in `logback.xml`.
- Remove deprecated `otel.instrumentation.jboss-logmanager.experimental.capture-mdc-attributes`
  in favor of `otel.instrumentation.jboss-logmanager.experimental.mdc-attributes.included`.
  The replacement treats `*` and `?` as glob wildcards and cannot match them literally.
- MongoDB spans in standalone library instrumentation capture query text only when opted in.
  Call `MongoTelemetryBuilder.setCaptureQueryText(true)` to enable capture.
- Remove the Log4j appender's `captureContextDataAttributes` XML attribute and
  `setCaptureContextDataAttributes` builder method, and the Logback appender's
  `captureMdcAttributes` and `captureLoggerContext` XML elements and corresponding setters.
  Use the `contextDataAttributesIncluded`, `mdcAttributesIncluded`, and
  `loggerContextAttributesIncluded` XML settings or `setContextDataAttributes`,
  `setMdcAttributes`, and `setLoggerContextAttributes` with `IncludeExclude`.
  Replace `captureLoggerContext=true` with `loggerContextAttributesIncluded=*`. The replacement MDC
  and context data selectors interpret `*` and `?` as glob wildcards, whereas the old settings
  matched them literally except for a lone `*`; literal patterns containing these characters cannot
  be expressed.
- Rename the GraphQL library builders' `setCaptureQuery` to `setCaptureDocument`. Document capture
  is now disabled by default; pass `true` to enable it.
- Remove `JmxTelemetryBuilder.setInternalMetricsSystemFilter` and
  `setInternalMetricsUnstableMetricsFilter`. Use `setBundledMetricsSystemFilter` and
  `setUnstableBundledMetricsFilter`, respectively. Empty selectors select nothing; use
  `IncludeExclude.builder().setIncluded("*").build()` to select all.
- Replace `SpringWebfluxClientTelemetry.addFilter(list)` and
  `addFilterAndRegisterReactorHook(list)` with `createFilter()` and
  `createFilterAndRegisterReactorHook()`, used with `WebClient.Builder.filter(...)`.
- The alpha `opentelemetry-javaagent-xxl-job-*` artifacts drop the patch version from their
  artifact IDs. Use suffixes `1.9`, `2.1`, `2.3`, and `common-1.9`.
- With `otel.instrumentation.spring-cloud-gateway.experimental-span-attributes=true`, replace
  the `spring-cloud-gateway.route.` attribute prefix with `spring.cloud.gateway.route.`.
- GenAI error type getters now return the final value. Returning `null` omits `error.type`; overrides
  should return `error == null ? null : error.getClass().getName()` for the exception-class fallback.
- AWS Bedrock `Converse` and `ConverseStream` span and metric input token totals now include cache
  reads and writes. If a query adds cache counts to the reported input total, remove that addition.
- RPC attribute getters return the final `error.type`; returning `null` omits it even when an
  exception exists.
- Messaging `MessagingAttributesGetter.getErrorType()` overrides now provide the final
  `error.type` value. Return `null` to omit it, or return `error == null ? null :
  error.getClass().getName()` for exception-class fallback.
- Remove `setCapturedHeaders(Collection<String>)` from the messaging attribute extractor and the
  AWS SDK v1 and v2, Kafka, NATS, RocketMQ, Spring Integration, and Spring Kafka builders.
  Use `setHeaders(IncludeExclude)` with the header names as included patterns. Omit entries
  containing `*` or `?` to preserve behavior; the old setter ignored them, but the selector
  treats them as wildcards.
- `DbClientAttributesGetter.getErrorType()` now returns the final `error.type`; returning `null`
  omits it even with an exception.
- Rename `io.opentelemetry.javaagent:opentelemetry-agent-for-testing` to
  `io.opentelemetry.javaagent:opentelemetry-javaagent-for-testing`.
- Apache HttpClient 4.3 library instrumentation no longer automatically emits
  `network.peer.address` or `network.peer.port` inferred from the route target.
  Use `server.address` and `server.port` for logical destination grouping.
- Standalone Lettuce `createTracing()` no longer infers `server.address` or `server.port` from
  the peer. Pass the configured URI to `createTracing(RedisURI)` or the complete cluster seed
  list to `createTracing(Iterable<RedisURI>)` to report the configured target.
- `HttpClientUrlTemplate.with(...)` now returns a context without activating it. Append
  `.makeCurrent()` when using the context in a scope.
- Rename `OkHttpTelemetry.createCallFactory(...)` to `instrument(...)`.
- Remove the standalone Guava instrumentation library and its async operation end strategy APIs.
- Java agent Logback MDC capture exports only application-owned MDC values, not agent-added trace,
  resource, or baggage values.
- Logback library appenders and the Spring Boot starter capture only application-owned MDC values,
  excluding OpenTelemetry-added trace and baggage values.
- Testing exporters now use delta-preferred metric temporality by default; up-down counters are
  cumulative.
- Remove the deprecated `ServicePeerAttributesExtractor`,
  `HttpClientServicePeerAttributesExtractor`, `ServicePeerResolver`, and
  `expectedPeerService()` APIs; use `ServerServiceAttributesExtractor`,
  `HttpClientServerServiceAttributesExtractor`, and `ServiceMappingResolver` instead. Replace
  `expectedPeerService()` with `TestServerServiceMapping.expectedMappedServiceName()` in
  service-mapping tests.
- Rename `GrpcTelemetryBuilder.setClientRequestMetadata` and
  `GrpcTelemetryBuilder.setServerRequestMetadata` to their `RequestHeaders` forms. Remove
  `setCapturedClientRequestMetadata` and `setCapturedServerRequestMetadata`.
- Remove `HostIdResource` and `HostIdResourceProvider` from `opentelemetry-resources`.
  Replace `HostIdResource.get()` with `HostResource.create(true)`, which also returns
  `host.name` and `host.arch` when available.
- Rename public library instrumentation entrypoints from `wrap`/`wrapXxx` to `instrument`
  overloads, retaining distinct `instrumentXxx` names where required.
- In `opentelemetry-instrumentation-api-incubator`, custom `RpcAttributesGetter` implementations
  must implement `getRpcSystemName` and `getRpcMethod`, returning the RPC system name and fully
  qualified method name such as `my.Service/Method`, respectively. The legacy `getSystem`,
  `getService`, and `getMethod` methods have been removed.
- In `opentelemetry-instrumentation-api-incubator`, remove calls to
  `RpcMetricsContextCustomizers.dualEmitContextCustomizer`. RPC metrics no longer require this
  context customizer.
- Replace `GrpcRequest.getLogicalHost()` and `getLogicalPort()` with `getServerAddress()` and
  `getServerPort()`. Unavailable ports are now `null` instead of `-1`.
  ([#16161](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16161))
- `TracedOnSubscribe.perSubscription(...)` now returns `Observable.OnSubscribe<T>` instead of
  `TracedOnSubscribe<T, REQUEST>`. Recompile consumers.
- Make the Netty 4.1 library's `NettyRequest` final; use it only as an opaque request view.
- Java HTTP Client's `addAttributesExtractor` now requires
  `AttributesExtractor<HttpRequest, HttpResponse<?>>`.
- Remove deprecated `otel.instrumentation.experimental.span-suppression-strategy` in favor of
  `otel.instrumentation.common.span-suppression-strategy`. In YAML, replace
  `java.common.span_suppression_strategy/development` with `java.common.span_suppression_strategy`.
- Remove deprecated `DeclarativeConfigPropertiesBridge` and
  `DeclarativeConfigPropertiesBridgeBuilder`. Read declarative configuration through
  `DeclarativeConfigProperties` or use `DeclarativeConfigBridge` to expose flat configuration.
- In `opentelemetry-instrumentation-api-incubator`, custom
  `MessagingAttributesGetter` implementations must implement `getMessageHeaderNames`, returning
  supported header names or an empty iterable for carriers without supported headers.
- Remove deprecated `ProcessResource.get()`. Replace it with `ProcessResource.create()` to omit
  command-line attributes, or `ProcessResource.create(true)` to retain them.
- The `TracingSqsMessageHandler` customization constructor now accepts an
  `Instrumenter<SQSMessage, Boolean>`.
- Remove `setSanitizeQuery(boolean)` and `setAddOperationNameToSpanName(boolean)` from the GraphQL
  Java 12.0 and 20.0 library builders. Use `setQuerySanitizationEnabled(boolean)` and
  `setOperationNameInSpanNameEnabled(boolean)` instead.
- In `AbstractHttpServerTest`, shared assertion methods are now final and indexed/concurrency
  helpers are private.
- Remove the deprecated `DbConnectionPoolMetrics.create(Meter, String)` and
  `create(Meter, String, Attributes)` overloads. Use the overloads accepting
  `OpenTelemetry`, the instrumentation name and the pool name instead.
- Remove `LettuceTelemetryBuilder.setEncodingSpanEventsEnabled` and command-encoding event support
  from the standalone Lettuce library. There is no replacement API.
- Remove `Experimental.setPreferJfrMetrics` and `Experimental.JMX_OVERLAPPING_JFR_METRICS` from the
  runtime telemetry library. Use `Experimental.setJfrMetrics` with an `IncludeExclude` selector
  specifying the metrics to source from JFR.
- Remove the deprecated standalone appender boolean setters and XML settings:
  Log4j `setCaptureMapMessageAttributes` / `captureMapMessageAttributes`, and Logback
  `setCaptureKeyValuePairAttributes` / `captureKeyValuePairAttributes`,
  `setCaptureLogstashMarkerAttributes` / `captureLogstashMarkerAttributes`, and
  `setCaptureLogstashStructuredArguments` / `captureLogstashStructuredArguments`.
  Replace the source-specific `setMapMessageAttributes`, `setKeyValuePairAttributes`,
  `setLogstashMarkerAttributes`, and `setLogstashStructuredArgumentAttributes` selectors and their
  XML included/excluded settings with `setStructuredAttributes(IncludeExclude)` and
  `structuredAttributesIncluded` / `structuredAttributesExcluded`. One selector filters all
  supported structured sources. Absent or empty selectors capture all structured attributes;
  an excluded `*` captures none.
- Rename `Experimental.setCaptureEnduserId` to `setCaptureUserName` in the Servlet 3.0 and 5.0
  libraries. Remove `UserAttributesCapturer.setScopeEnabled(boolean)` and
  `UserAttributesCapturer.setScopeGrantedAuthorityPrefix(String)`, and remove
  `UserConfig.isScopeEnabled()` from `opentelemetry-instrumentation-api-incubator`.
- Remove deprecated `Experimental.setCaptureRequestParameters` from Servlet 3.0 and Servlet 5.0
  libraries. Use `Experimental.setRequestParameters` with an `IncludeExclude` selector instead.
- Remove deprecated `otel.instrumentation.servlet.experimental.capture-request-parameters` in favor of
  `otel.instrumentation.servlet.experimental.request-parameters.included`.
- With `otel.instrumentation.spring-webmvc.experimental-span-attributes=true`, replace
  `spring-webmvc.view.name` and `spring-webmvc.view.type` with `spring.webmvc.view.name` and
  `spring.webmvc.view.type`.
- Remove deprecated `ProcessMetrics` and `SystemMetrics.registerObservers(Meter)` from
  `opentelemetry-oshi`. Use `SystemMetrics.registerObservers(OpenTelemetry)` for system metrics.
- With `otel.instrumentation.apache-elasticjob.experimental-span-attributes=true`, replace the
  `scheduling.apache-elasticjob.` span attribute prefix with `elasticjob.`.
- Move `CodeAttributesGetter`, `CodeAttributesExtractor`, and `CodeSpanNameExtractor` from
  `io.opentelemetry.instrumentation.api.incubator.semconv.code` in
  `opentelemetry-instrumentation-api-incubator` to `io.opentelemetry.instrumentation.api.semconv.code`
  in `opentelemetry-instrumentation-api`.
  Rename `CodeAttributesGetter#getMethodName` to `getCodeMethodName`.
- With `otel.instrumentation.powerjob.experimental-span-attributes=true`, replace the
  `scheduling.powerjob.` span attribute prefix with `powerjob.`.
- Remove the global switch `otel.javaagent.experimental.indy`. Non-inline advice is now always
  enabled for eligible instrumentation.
  ([#20377](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20377))
- Remove deprecated `setCapturedRequestHeaders` and `setCapturedResponseHeaders` methods from
  HTTP library telemetry builders. Use `setRequestHeaders` and `setResponseHeaders`
  with `IncludeExclude` selectors instead. Selector patterns interpret `*` and `?` as wildcards
  rather than literal header-name characters.
- Remove the deprecated Elasticsearch REST library instrumentation. Use the Elasticsearch
  Java API Client's native OpenTelemetry support, or the Java agent for direct RestClient usage.
  Java agent instrumentation is unaffected.
- With `otel.instrumentation.xxl-job.experimental-span-attributes=true`, replace the
  `scheduling.xxl-job.` span attribute prefix with `xxl_job.` and update
  `job.system` filters from `xxl-job` to `xxl_job`.
- Remove deprecated `setCapturedRequestHeaders` and `setCapturedResponseHeaders` methods from
  Ktor 1.0 configuration, and the `capturedRequestHeaders` and `capturedResponseHeaders`
  overloads from Ktor 2.0/3.0 builders. Use `requestHeaders` and `responseHeaders` with
  `IncludeExclude` selectors instead. Selector patterns interpret `*` and `?` as wildcards
  rather than literal header-name characters.
- Rename Ktor 1.0 configuration methods to match Ktor 2.0/3.0:
  `setRequestHeaders` to `requestHeaders`, `setResponseHeaders` to `responseHeaders`,
  `setKnownMethods` to `knownMethods`, `addAttributesExtractor` to `attributesExtractor`,
  `setSpanNameExtractorCustomizer` to `spanNameExtractor`, `setStatusExtractor` to
  `spanStatusExtractor`, and `setSpanKindExtractor` to `spanKindExtractor`.
- Rename `setOpenTelemetry` to `openTelemetry` in Ktor 1.0 configuration and Ktor 2.0/3.0
  client and server builders.
- Remove legacy database APIs from `io.opentelemetry.instrumentation:opentelemetry-instrumentation-api-incubator`.
  Replace `DbClientAttributesGetter.getDbSystem`, `getDbName`, and `getDbOperation` with
  `getDbSystemName`, `getDbNamespace`, and `getDbOperationName`. Return canonical system names
  such as `oracle.db` and `h2database` from `getDbSystemName`; extractors no longer translate
  legacy system names. Remove overrides of `getUser` and `getConnectionString`, which have no
  stable database attribute replacements. SQL getters use
  `getRawQueryTexts` instead of `getRawQueryTextsForOldSemconv`; use
  `DbClientSpanNameExtractor.create` instead of `createWithGenericOldSpanName`.
  Remove `SqlClientAttributesExtractorBuilder.setTableAttribute`; enable
  `setSingleOperationAndCollection(true)` to derive `db.collection.name` for systems that support
  only one collection and operation per non-batch query.
- Remove `SqlQueryAnalyzer.analyzeWithSummary` from
  `io.opentelemetry.instrumentation:opentelemetry-instrumentation-api-incubator` for 3.0.
  Use `SqlQueryAnalyzer.analyze`, which now always produces query summaries when sanitization is
  enabled.
- Remove `SqlQuery.createWithSummary(queryText, storedProcedureName, querySummary)` from
  `io.opentelemetry.instrumentation:opentelemetry-instrumentation-api-incubator`.
  Use `SqlQuery.create(queryText, null, null, storedProcedureName, querySummary)` instead.
  The existing three-argument `SqlQuery.create(queryText, operationName, target)` retains its
  operation/collection and stored-procedure semantics; it is not a replacement for
  `createWithSummary`.
- Remove `MessageOperation` and its overloads in the messaging attribute, span-name and span-kind
  extractors from `opentelemetry-instrumentation-api-incubator`.
  `MessagingAttributesGetter` no longer requires or exposes `getMessageBodySize()` or
  `getMessageEnvelopeSize()`.
- Remove `MessageHeaderUtil` from `testing-common`. Replace `headerAttributeKey(headerName)` with
  `AttributeKey.stringArrayKey("messaging.header." + headerName)`.
- Remove `SqlDialect.DOUBLE_QUOTES_ARE_STRING_LITERALS` and `DOUBLE_QUOTES_ARE_IDENTIFIERS`.
  Use `SqlDialect.UNKNOWN` for string literals. For identifiers, use
  `SqlDialect.forDbSystemName(dbSystemName)` for a supported database system, or
  `SqlDialect.builder().setDoubleQuotesAreIdentifiers(true).build()` to select this behavior
  explicitly.
- Remove `FailsafeTelemetry.createCircuitBreaker` and `createRetryPolicy`. Use
  `instrument(CircuitBreaker, String)` and `instrument(RetryPolicy, String)`, respectively.
- Remove the delegate-taking `HikariTelemetry.createMetricsTrackerFactory` overloads. Use
  `instrument(MetricsTrackerFactory)` or `instrument(MetricsTrackerFactory, Attributes)` instead.

### 🚫 Deprecations

- Deprecate `NetworkAttributesGetter.getNetworkLocalInetSocketAddress()` and
  `getNetworkPeerInetSocketAddress()` in favor of `getNetworkLocalSocketAddress()` and
  `getNetworkPeerSocketAddress()`.
- Deprecate both `Java8BytecodeBridge` classes in `javaagent-extension-api` and `testing-common`
  in favor of direct `Context`, `Span`, and `Baggage` APIs now that non-inline instrumentation
  is the default.

## Version 2.32.0 (2026-10-03)

This release targets the OpenTelemetry SDK 1.66.0.

Note that many artifacts have the `-alpha` suffix attached to their version
number, reflecting that they will continue to have breaking changes. Please see
[VERSIONING.md](https://github.com/open-telemetry/opentelemetry-java-instrumentation/blob/main/VERSIONING.md#opentelemetry-java-instrumentation-versioning)
for more details.

### ⚠️ Breaking changes to non-stable APIs

- Remove the deprecated `HostIdResource.REGISTRY_QUERY` constant.
  ([#19778](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19778))
- The `ExperimentalJmxMetricHandler` SPI now requires implementations to provide `getMetricNames()`.
  ([#19781](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19781))
- Add the required `isRequestStreaming(REQUEST)` method to `GenAiAttributesGetter`.
  ([#19879](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19879))
- The experimental `java.common.messaging.headers/development` YAML selector no longer configures
  header capture. Use `java.common.messaging.headers` instead.
  ([#20260](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20260))

### 🚫 Deprecations

- Add `RocketMqTelemetry.wrap(DefaultMQProducer)` for single-message and batch producer
  instrumentation, fixing batch context propagation by injecting context before message encoding.
  Deprecate `RocketMqTelemetry.createSendMessageHook()` in favor of the wrapper.
  ([#20479](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20479))
- Deprecate `otel.jmx.target.system` in favor of `otel.jmx.metrics.experimental.included`.
  ([#19783](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19783))
- Deprecate `otel.instrumentation.elasticsearch.capture-search-query`. It will be removed in 3.0,
  when search query bodies are always captured. There is no replacement.
  ([#19675](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19675))
- Deprecate `otel.instrumentation.opensearch.capture-search-query`. It will be removed in 3.0,
  when search query bodies are always captured. There is no replacement. Sanitization remains
  enabled by default and configurable with `otel.instrumentation.opensearch.query-sanitization.enabled`.
  ([#19837](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19837))
- Deprecate `otel.jmx.enabled` in favor of `otel.instrumentation.jmx.enabled` to align with
  other instrumentation enablement properties.
  ([#19945](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19945))
- Deprecate automatic rewriting of `VirtualField.find(Class, Class)` calls in inlined javaagent
  advice. Instead, look up the `VirtualField` once and store it in a helper class's `static final`
  field. The `find` method itself remains supported.
  ([#19980](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19980))
- Deprecate the Elasticsearch REST library instrumentation. Use the Elasticsearch Java API Client's
  native OpenTelemetry support, or the Java agent for direct `RestClient` usage. Java agent
  instrumentation is unaffected.
  ([#19995](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19995))
- Deprecate `otel.instrumentation.messaging.experimental.receive-telemetry.enabled` in favor of
  `otel.instrumentation.common.messaging.experimental.receive-telemetry.enabled`. For headers,
  replace `otel.instrumentation.messaging.experimental.headers.included` and `.excluded` with
  `otel.instrumentation.common.messaging.headers.included` and `.excluded`. Also deprecate
  `otel.instrumentation.messaging.experimental.capture-headers` in favor of
  `otel.instrumentation.common.messaging.headers.included`. Stable selectors take precedence per
  leaf.
  ([#20060](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20060),
  [#20260](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20260))
- Deprecate the `.included` / `.excluded` properties under
  `otel.instrumentation.log4j-appender.experimental.map-message-attributes`,
  `otel.instrumentation.logback-appender.experimental.key-value-pair-attributes`,
  `otel.instrumentation.logback-appender.experimental.logstash-marker-attributes`, and
  `otel.instrumentation.logback-appender.experimental.logstash-structured-argument-attributes`
  in favor of the stable and unified
  `otel.instrumentation.common.logging.structured-attributes.included` / `.excluded`.
  ([#20066](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20066))
- Deprecate `otel.instrumentation.couchbase.experimental-span-attributes` in favor of
  `otel.instrumentation.couchbase.emit-experimental-telemetry`, a broader name for experimental
  attributes and internal spans from the underlying Couchbase client.
  ([#20117](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20117))
- Deprecate `otel.traces.sampler=linksbased_parentbased_always_on` with no replacement and
  declarative `rule_based_routing` in favor of the SDK incubator composite/development `rule_based`
  sampler, whose configuration and matching behavior differ.
  ([#20249](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20249))
- Promote controller and view telemetry configuration to the stable properties
  `otel.instrumentation.common.controller-telemetry.enabled` and
  `otel.instrumentation.common.view-telemetry.enabled`, deprecating
  `otel.instrumentation.common.experimental.controller-telemetry.enabled` and
  `otel.instrumentation.common.experimental.view-telemetry.enabled`.
  ([#20258](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20258))
- Promote Java agent span suppression configuration to the stable property
  `otel.instrumentation.common.span-suppression-strategy`, deprecating
  `otel.instrumentation.experimental.span-suppression-strategy`.
  ([#20259](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20259))
- Deprecate `otel.instrumentation.oshi.experimental-metrics.enabled`,
  `ProcessMetrics`, and its `registerObservers(...)` methods in favor of `jvm.memory.used` and
  `jvm.cpu.time`.
  ([#20323](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20323))
- Deprecate `SystemMetrics.registerObservers(Meter)` in the OSHI library instrumentation in favor of
  `SystemMetrics.registerObservers(OpenTelemetry)`.
  ([#20263](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20263))
- In declarative configuration YAML, deprecate dotted selectors in the
  `distribution.javaagent.instrumentation.enabled` and `.disabled` lists. Use `reactor_3_1`
  instead of `reactor_3.1`. Flat-property names such as `otel.instrumentation.reactor-3.1.enabled`
  are unchanged.
  ([#20326](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20326))

### 🌟 New javaagent instrumentation

- Add Redisson database connection pool metrics for versions 2.3.0 through 3.25.
  ([#19152](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19152),
  [#19634](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19634))
- Add Java agent instrumentation for Pekko remoting so trace context propagates across remote calls.
  ([#19823](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19823))

### 📈 Enhancements

- Expand the upcoming 3.0 database semantic conventions behind `otel.semconv-stability.opt-in=database`,
  including configured server targets and span names, endpoint validation, network-peer attributes,
  Redis namespaces, operation names, error types, query text, and connection pool metric names and
  database identity for Cassandra, ClickHouse, Couchbase, Elasticsearch, Geode, HBase, JDBC, Redis
  clients, MongoDB, OpenSearch, R2DBC, Spymemcached, and Vert.x.
  ([#19728](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19728),
  [#19747](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19747),
  [#19749](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19749),
  [#19753](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19753),
  [#19757](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19757),
  [#19795](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19795),
  [#19830](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19830),
  [#19831](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19831),
  [#19832](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19832),
  [#19834](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19834),
  [#19838](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19838),
  [#19839](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19839),
  [#19844](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19844),
  [#19845](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19845),
  [#19846](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19846),
  [#19848](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19848),
  [#19850](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19850),
  [#19864](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19864),
  [#19868](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19868),
  [#19872](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19872),
  [#19877](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19877),
  [#19883](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19883),
  [#19901](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19901),
  [#19902](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19902),
  [#19903](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19903),
  [#19904](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19904),
  [#19981](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19981),
  [#19983](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19983),
  [#19986](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19986),
  [#19988](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19988),
  [#20008](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20008),
  [#20011](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20011),
  [#20015](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20015),
  [#20017](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20017),
  [#20041](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20041),
  [#20065](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20065),
  [#20068](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20068),
  [#20070](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20070),
  [#20071](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20071),
  [#20072](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20072),
  [#20073](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20073),
  [#20074](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20074),
  [#20075](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20075),
  [#20076](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20076),
  [#20077](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20077),
  [#20078](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20078),
  [#20080](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20080),
  [#20082](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20082),
  [#20084](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20084),
  [#20086](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20086),
  [#20089](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20089),
  [#20105](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20105))
- Expand the upcoming 3.0 messaging semantic conventions behind `otel.semconv-stability.opt-in=messaging`,
  including operation-based spans, client and process metrics, per-message batch creation and
  propagation, consistent timestamps, durable subscription names, and duplicate processing
  suppression for Camel, Kafka Connect, JMS, SQS, and RocketMQ.
  ([#19483](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19483),
  [#19485](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19485),
  [#19503](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19503),
  [#19517](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19517),
  [#19915](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19915),
  [#20045](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20045),
  [#20067](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20067),
  [#20144](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20144))
- Kafka spans and metrics now include `messaging.kafka.cluster.id` once cluster metadata is
  resolved.
  ([#18978](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18978))
- Add SQL database attributes to AWS SDK v2 RDS Data API `ExecuteStatement` and
  `BatchExecuteStatement` spans.
  ([#19259](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19259))
- Add `WARNING` logs for invalid or empty extension locations and failed extension JAR loads, plus
  `FINE` logs for successfully loaded extension JARs.
  ([#19584](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19584))
- The JMX metrics library now includes the experimental Kafka broker metrics target.
  ([#19722](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19722))
- Update the descriptions of `kafka.connect.connector.status` and `kafka.connect.task.status` to
  omit the listed supported state values.
  ([#19724](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19724))
- Geode database client spans now include `server.address` and `server.port` when the region's pool
  has exactly one configured server.
  ([#19748](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19748))
- Add exception-log support for HBase database clients, SofaRPC clients and servers, and GWT RPC
  with `otel.semconv.exception.signal.preview=logs`.
  ([#19750](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19750),
  [#20253](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20253),
  [#20254](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20254))
- Add `server.address` and `server.port` attributes to Couchbase database spans.
  ([#19758](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19758))
- Add metric-name filtering for JMX metrics with `otel.jmx.metrics.included` and
  `otel.jmx.metrics.excluded`, or `JmxTelemetryBuilder.setMetrics(IncludeExclude)` in the library.
  ([#19782](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19782))
- RabbitMQ spans now include `messaging.rabbitmq.vhost.name` and `messaging.rabbitmq.cluster.name`
  when `otel.instrumentation.rabbitmq.experimental-span-attributes=true`.
  ([#19822](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19822))
- JMX metric creation messages are now logged at `FINE` instead of `INFO`, reducing default log
  noise.
  ([#19825](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19825))
- Akka HTTP server spans now include the remote peer address in network peer address attributes.
  ([#19840](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19840))
- Pekko HTTP server spans now include `client.address` from the socket peer for HTTP/1.1 and HTTP/2
  requests.
  ([#19841](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19841))
- Add the `network.protocol.version` attribute to Spring WebFlux 5.0 client request duration
  metrics.
  ([#19842](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19842))
- Ratpack HTTP client spans now include the `network.protocol.version` attribute.
  ([#19843](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19843))
- Add `otel.instrumentation.opensearch.query-sanitization.enabled` (default `true`) to control
  whether captured search query bodies are sanitized; set it to `false` to capture them verbatim.
  ([#19869](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19869))
- GenAI spans now include the `gen_ai.request.stream` attribute when the request uses streaming.
  ([#19879](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19879))
- OpenAI Java 1.1 instrumentation now reports cached input token counts as
  `gen_ai.usage.cache_read.input_tokens` and reasoning output token counts as
  `gen_ai.usage.reasoning.output_tokens` when usage details are available.
  ([#19906](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19906))
- Extend Couchbase Java agent instrumentation to support SDK 3.0.x.
  ([#19996](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19996))
- Add the `aws.bedrock.guardrail.id` span attribute to AWS Bedrock Runtime requests when a guardrail
  identifier is configured.
  ([#20040](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20040))
- Make `host.id` resource detection opt-in for the Java agent with
  `otel.resource.providers.host-id.enabled=true`.
  ([#20099](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20099))
- Add mode-aware semantic-conventions schema URLs to database, messaging, and RPC telemetry scopes.
  ([#20127](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20127))
- Add the semantic-conventions schema URL to runtime JVM metrics covered by the schema.
  ([#20255](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20255))
- GraphQL operation spans now use the OpenTelemetry semantic conventions v1.44.0 schema URL.
  ([#20262](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20262))
- Add the semantic-conventions schema URL to OSHI system metrics.
  ([#20263](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20263))

### 🛠️ Bug fixes

- Lettuce 5.1 client spans for Redis command failures now have error status.
  ([#19075](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19075))
- Prevent javaagent startup deadlocks caused by lazy context-storage initialization under
  class-loader locks.
  ([#19265](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19265))
- Fix high-cardinality NATS JetStream settlement span names. Use `$JS.ACK publish` under legacy
  semantic conventions.
  ([#19396](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19396))
- Fix context propagation for tail-delegated Kotlin `@WithSpan` methods so their spans retain the
  correct caller context.
  ([#19446](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19446))
- Fix Camel asynchronous sends so context scopes close on the thread that started the send.
  ([#19503](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19503))
- Fix Vert.x HTTP client tracing when a request is flushed with `sendHead()` and later completed
  with `end()`, so the server span is parented to the exported client span.
  ([#19547](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19547))
- Handle cyclic exception cause chains without hanging error extraction across instrumentations or
  JMX rule parsing.
  ([#19625](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19625))
- Sanitize captured Elasticsearch REST Java agent search query bodies by default, replacing
  literal values with `?` while preserving the query structure. Disable sanitization with
  `otel.instrumentation.elasticsearch.query-sanitization.enabled=false`.
  ([#19675](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19675))
- Prevent duplicate Pulsar listener instrumentation and suppress duplicate receive spans during
  nested deliveries, preserving the parent context for processing spans.
  ([#19699](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19699),
  [#20137](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20137))
- Apache HttpAsyncClient pipelined requests now produce client spans.
  ([#19710](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19710))
- Async Thrift server requests following a failed request on the same connection are no longer
  incorrectly reported as errors.
  ([#19712](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19712))
- Suppress duplicate Apache Commons Pool metrics for pools backing an Apache DBCP `BasicDataSource`
  when both instrumentations are enabled.
  ([#19721](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19721))
- Fix Spring Boot starter debug logging when `otel.spring-starter.debug=true`.
  ([#19725](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19725),
  [#20034](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20034))
- Fix duplicate processing spans and metrics across Spring Rabbit, RabbitMQ, and Spring
  Integration, preserving telemetry for separately registered consumers and correctly parented
  handler spans.
  ([#19732](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19732),
  [#20138](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20138),
  [#20200](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20200))
- Oracle UCP pool metrics now use a JDBC-derived name instead of the generated UCP name,
  consolidating pools connected to the same database under a consistent `pool.name` value.
  ([#19745](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19745))
- Populate Redis command names for client spans when using Lettuce 6.0.0–6.0.2.
  ([#19763](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19763))
- Fix `@SpanAttribute` handling so generic values and arrays are recorded correctly as span
  attributes.
  ([#19785](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19785))
- Avoid NullPointerExceptions when ending partially initialized Jedis requests or when JSF cannot
  derive a server span name.
  ([#19805](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19805))
- Fix class-loader instrumentation so the javaagent no longer injects its rewritten
  `java.lang.ClassLoader` stub as a helper.
  ([#19811](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19811))
- Pekko HTTP/2 server requests are now traced.
  ([#19817](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19817))
- Handle negative choice indices in OpenAI streaming chat completions.
  ([#19827](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19827))
- Pekko HTTP requests rejected during parsing now produce server spans with their response status
  and customized response headers.
  ([#19829](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19829))
- OpenAI chat completion spans now use the `CLIENT` span kind.
  ([#19858](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19858))
- Fix missing RocketMQ message-consumption spans for an additional `ConsumeService` constructor
  overload.
  ([#19860](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19860))
- Fix context propagation for Pekko batched tasks so spans created inside scheduled futures retain
  their correct parent.
  ([#19862](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19862))
- Limit captured OpenSearch query bodies to 32,768 characters, matching the Elasticsearch query
  capture limit.
  ([#19870](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19870))
- OpenSearch query body capture now uses the configured JSON provider, preserving mapper-specific
  serialization settings.
  ([#19875](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19875))
- Thrift server instrumentation skips repeated context-propagation fields after starting the request
  span.
  ([#19895](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19895))
- Fix a race in Ratpack protocol-version capture so spans record the correct protocol version.
  ([#19911](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19911))
- AWS Lambda instrumentation now extracts the X-Ray trace header from `Context.getXrayTraceId()` to
  continue the incoming trace.
  ([#19920](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19920))
- Fix a context scope leak in Thrift server request processing.
  ([#19925](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19925))
- Allow the Java agent to process H2’s `org.h2.command.dml.Update$$Lambda` class.
  ([#19993](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19993))
- The Java agent now starts when its JAR is already on the bootstrap class path without appending
  the JAR to bootstrap search again.
  ([#20001](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20001))
- The JDBC `OpenTelemetryDriver` now honors `otel.instrumentation.jdbc.query-sanitization.enabled`,
  so JDBC-specific query sanitization can override the common setting.
  ([#20020](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20020))
- Fix inaccurate durations for Kafka producer and consumer interceptor spans by ending them
  immediately, since the interceptors cannot measure broker send or poll time.
  ([#20044](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20044))
- Vert.x SQL client 5 query spans now report `db.name`, `server.address`, and `server.port` for
  connections configured with `connectingTo` suppliers.
  ([#20050](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20050))
- Keep Java agent and Spring Boot declarative configuration customizers working with OpenTelemetry
  SDK 1.66.0.
  ([#20109](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20109))
- Prevent truncation of sanitized database and search queries from splitting Unicode surrogate
  pairs.
  ([#20123](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20123))
- Prevent duplicate Kafka processing spans across Kafka Connect, Kafka Streams, Reactor Kafka,
  and Vert.x, including asynchronous handoffs, without suppressing unrelated batches.
  ([#20139](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20139),
  [#20142](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20142),
  [#20143](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20143))
- Avoid duplicate JMS processing spans across JMS, Spring JMS, Camel, and SJMS listener layers.
  ([#20140](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20140))
- Apache ShenYu server instrumentation no longer throws when route metadata is null, allowing
  request processing to continue without a route value.
  ([#20148](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20148))
- Record exceptions handled by Spring Rabbit error handlers on the message-processing span.
  ([#20178](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20178))
- Fix database-system detection for Vert.x SQL client pools wrapped by Vert.x 5.2.
  ([#20191](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20191))
- Reactor instrumentation now propagates context values through externally driven publisher
  callbacks even when the captured context has no valid span.
  ([#20192](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20192))
- Spring Cloud AWS SQS processing spans now end when asynchronous listeners complete, recording
  their eventual failures or cancellation status.
  ([#20193](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20193))
- AWS SDK v1 SQS processing spans now end with callback failures and restore the previous context
  when `forEach` or `forEachRemaining` handlers throw.
  ([#20194](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20194))
- Prevent duplicate SQS processing spans when nested AWS Lambda handlers process the same event.
  ([#20195](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20195))
- Spring MVC server spans for Spring Boot Actuator endpoints now include the `http.route` attribute.
  ([#20216](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20216))
- Fix missing reflection hints for Spring Kafka listener interceptor fields and OAuth bearer JWT
  classes in GraalVM native images.
  ([#20332](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/20332))

## Version 2.31.1 (2026-08-23)

This release targets the OpenTelemetry SDK 1.65.0.

Note that many artifacts have the `-alpha` suffix attached to their version
number, reflecting that they will continue to have breaking changes. Please see
[VERSIONING.md](https://github.com/open-telemetry/opentelemetry-java-instrumentation/blob/main/VERSIONING.md#opentelemetry-java-instrumentation-versioning)
for more details.

### 🛠️ Bug fixes

- Restore stable semantic convention APIs to the compile classpaths of the Spring Boot
  autoconfigure and starter artifacts.
  ([#19754](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19754))

## Version 2.31.0 (2026-08-20)

This release targets the OpenTelemetry SDK 1.65.0.

Note that many artifacts have the `-alpha` suffix attached to their version
number, reflecting that they will continue to have breaking changes. Please see
[VERSIONING.md](https://github.com/open-telemetry/opentelemetry-java-instrumentation/blob/main/VERSIONING.md#opentelemetry-java-instrumentation-versioning)
for more details.

### ⚠️ Breaking changes to non-stable APIs

- Remove the deprecated `ConfigPropertiesBackedConfigProvider` and its `create(ConfigProperties)`
  compatibility API from the declarative config bridge.
  ([#19305](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19305))
- Stop exposing `opentelemetry-instrumentation-api-incubator` on library instrumentation compile
  classpaths.
  ([#19612](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19612))

### 🚫 Deprecations

- Deprecate `otel.instrumentation.experimental.span-suppression-strategy` in favor of
  `Experimental.setSpanSuppressionStrategy(...)`.
  ([#19180](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19180))
- Deprecate `HostIdResource.REGISTRY_QUERY` in favor of the absolute-path `reg.exe` lookup used by
  `HostIdResource`.
  ([#19293](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19293))
- Deprecate `MessageOperation` in favor of `MessagingOperationType`, and the `MessageOperation`
  overloads of `MessagingAttributesExtractor`, `MessagingConsumerMetrics`,
  `MessagingProducerMetrics`, `MessagingSpanKindExtractor`, and `MessagingSpanNameExtractor` in
  favor of the corresponding `MessagingOperationType` APIs.
  ([#19357](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19357))
- Deprecate `otel.traces.exporter=zipkin` in favor of `otel.traces.exporter=otlp`, and
  `otel.exporter.zipkin.endpoint` in favor of `otel.exporter.otlp.traces.endpoint`.
  ([#19400](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19400))
- Deprecate `OpenTelemetryMeterRegistryBuilder#setMicrometerHistogramGaugesEnabled(boolean)` in
  favor of
  `Experimental#setMicrometerHistogramGaugesEnabled(OpenTelemetryMeterRegistryBuilder, boolean)`.
  ([#19404](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19404))
- Deprecate legacy gRPC metadata, messaging header, and servlet request-parameter capture properties
  and APIs in favor of selector-based `.included` / `.excluded` configuration and `IncludeExclude`
  APIs.
  ([#19494](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19494),
  [#19522](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19522),
  [#19523](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19523),
  [#19638](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19638))
- Deprecate `otel.instrumentation.runtime-telemetry.experimental.prefer-jfr` in favor of
  `otel.instrumentation.runtime-telemetry.experimental.jfr-metrics.included`, and
  `setPreferJfrMetrics(...)` in favor of `setJfrMetrics(RuntimeTelemetryBuilder, IncludeExclude)`.
  ([#19495](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19495))
- Deprecate boolean and capture-list configuration for MDC/context data, map messages, key-value
  pairs, logger context, Logstash markers, and structured arguments in favor of `.included` /
  `.excluded` selectors and `IncludeExclude` APIs.
  ([#19519](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19519),
  [#19520](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19520),
  [#19521](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19521),
  [#19599](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19599),
  [#19600](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19600),
  [#19605](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19605),
  [#19609](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19609),
  [#19610](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19610))
- Deprecate the declarative configuration field `general.semconv_stability.opt_in` in favor of
  `general.stability_opt_in_list`, and
  `general.sanitization.url.sensitive_query_parameters/development` in favor of
  `general.sanitization.url.sensitive_query_parameters`.
  ([#19561](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19561))
- Deprecate `otel.instrumentation.graphql.add-operation-name-to-span-name.enabled` in favor of
  `otel.instrumentation.graphql.operation-name-in-span-name.enabled`, and
  `otel.instrumentation.runtime-telemetry.package-emitter.enabled` / `jars-per-second` in favor of
  `otel.instrumentation.runtime-telemetry.experimental.package-emitter.enabled` / `jars-per-second`.
  ([#19573](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19573))
- Deprecate captured request and response header builder methods across HTTP library
  instrumentations in favor of selector-based `requestHeaders(IncludeExclude)` and
  `responseHeaders(IncludeExclude)` APIs.
  ([#19598](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19598),
  [#19601](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19601),
  [#19602](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19602),
  [#19603](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19603),
  [#19604](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19604),
  [#19606](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19606),
  [#19607](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19607),
  [#19608](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19608))
- Deprecate `otel.instrumentation.micrometer.histogram-gauges.enabled` in favor of
  `otel.instrumentation.micrometer.experimental.histogram-gauges.enabled`.
  ([#19613](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19613))

### 🌟 New javaagent instrumentation

- Add Apache Commons Pool 2 instrumentation for object pool metrics.
  ([#19091](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19091))
- Add Apache HBase client 1.0 javaagent instrumentation.
  ([#19243](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19243))
- Add Redisson connection pool metrics for 3.26+.
  ([#19392](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19392))
- Add support for OpenTelemetry API 1.65 incubator metrics in the Java agent.
  ([#19456](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19456))
- Add Tomcat DBCP 8.0 javaagent instrumentation for database pool metrics.
  ([#19472](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19472))

### 📈 Enhancements

- Add opt-in OSGi bundle metadata for selected instrumentation, API, and SDK extension artifacts so
  they can be consumed directly in OSGi runtimes.
  ([#18995](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18995))
- Add `cassandra.compaction.progress.completed` and `cassandra.compaction.progress.size` gauges for
  in-flight Cassandra compactions.
  ([#19290](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19290))
- Preview the upcoming 3.0 messaging semantic conventions behind
  `otel.semconv-stability.opt-in=messaging` across AWS SQS and Lambda, JMS, Kafka, NATS, Pulsar,
  RabbitMQ, RocketMQ, Spring Integration, and Spring messaging instrumentations.
  ([#19347](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19347),
  [#19348](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19348),
  [#19349](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19349),
  [#19350](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19350),
  [#19351](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19351),
  [#19353](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19353),
  [#19354](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19354),
  [#19355](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19355),
  [#19356](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19356),
  [#19476](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19476),
  [#19477](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19477),
  [#19478](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19478),
  [#19479](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19479),
  [#19480](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19480),
  [#19481](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19481),
  [#19482](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19482),
  [#19486](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19486),
  [#19487](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19487),
  [#19499](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19499),
  [#19500](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19500),
  [#19504](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19504),
  [#19505](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19505),
  [#19507](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19507),
  [#19508](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19508),
  [#19535](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19535),
  [#19544](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19544),
  [#19565](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19565),
  [#19567](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19567),
  [#19639](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19639),
  [#19640](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19640))
- Under the upcoming 3.0 RPC semantic conventions behind `otel.semconv-stability.opt-in=rpc`,
  Dubbo requests to unknown services emit server spans even when decoding fails before
  `DubboProtocol.getInvoker()`, and record the original method in `rpc.method_original`.
  ([#16668](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16668))
- Log4j context data now includes `baggage.*` entries even when there is no current span.
  ([#19378](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19378))
- When `otel.instrumentation.common.v3-preview=true`, the Micrometer bridge no longer exports `.max`
  gauges for `Timer` and `DistributionSummary`.
  ([#19397](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19397))
- Add the `IncludeExclude` selector API to `opentelemetry-instrumentation-api` for matching strings
  against included and excluded glob patterns.
  ([#19451](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19451))
- Emit Cassandra driver 3 consistency, coordinator, page size, idempotence, and speculative
  execution attributes.
  ([#19629](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19629))
- Expand the upcoming 3.0 database semantic conventions behind
  `otel.semconv-stability.opt-in=database`, including operation names, namespaces, collection names,
  operation parameters, batch telemetry, and error types for Couchbase, Redis clients, Elasticsearch,
  R2DBC, JDBC, ClickHouse, MongoDB, and HBase.
  ([#19616](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19616),
  [#19623](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19623),
  [#19664](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19664),
  [#19665](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19665),
  [#19668](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19668),
  [#19670](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19670),
  [#19704](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19704),
  [#19705](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19705),
  [#19706](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19706),
  [#19707](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19707),
  [#19708](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19708))
- Add `otel.instrumentation.influxdb.query-sanitization.enabled` to control InfluxDB query
  sanitization, taking precedence over `otel.instrumentation.common.db.query-sanitization.enabled`.
  ([#19703](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19703))

### 🛠️ Bug fixes

- Use stable database-derived metric names for unnamed Alibaba Druid, c3p0, Tomcat JDBC, HikariCP,
  and Vibur connection pools.
  ([#19108](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19108),
  [#19159](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19159),
  [#19173](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19173),
  [#19470](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19470),
  [#19471](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19471))
- Apache DBCP 2.0 metrics now register when the pool starts even without JMX registration, and they
  unregister on `close()`.
  ([#19160](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19160))
- Skip instrumenting JDK tools launched from `$JAVA_HOME/bin` unless `otel.javaagent.enabled=true`
  is set.
  ([#19203](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19203))
- Fix Jetty JMX metrics to emit `jetty.select.count` instead of `jetty.io.select.count` for
  select-call counts.
  ([#19249](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19249))
- Fix Redisson connection pool permits leaking when a waiting async command is cancelled.
  ([#19340](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19340))
- Fix Spring WebFlux route detection so controller spans keep a readable route name on JDK 21+.
  ([#19365](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19365))
- Normalize IPv6 JDBC `server.address` values to bare addresses instead of bracketed literals.
  ([#19366](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19366))
- Fix Lettuce 5.1 instrumentation with indy by injecting
  `io.lettuce.core.protocol.OtelCommandArgsUtil` as a helper class.
  ([#19373](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19373))
- Add a 2-second timeout to `host.id` resource detection so slow lookup commands no longer block SDK
  startup.
  ([#19377](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19377))
- Fix azure-core instrumentation so applications that do not use the OpenTelemetry API still get
  Azure SDK tracing.
  ([#19387](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19387))
- MySQL JDBC URL parsing now handles hosts, ports, and query parameters in non-standard URL forms
  more reliably.
  ([#19394](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19394))
- Preload `MethodHandle$1` during agent startup to avoid `ClassCircularityError` on JDK 17 that can
  break invokedynamic call site linking.
  ([#19398](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19398))
- Redact sensitive data from AWS SigV4 query parameters, AWS Lambda API Gateway and Elasticsearch REST
  URLs, embedded URL credentials, and process command lines.
  ([#19422](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19422),
  [#19424](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19424),
  [#19425](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19425),
  [#19514](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19514))
- Fix Micrometer custom meter naming and prevent metric descriptions from leaking between related
  instruments or registries.
  ([#19463](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19463),
  [#19466](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19466),
  [#19467](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19467))
- Fix `activemq.destination.temp.utilization` to convert `%` values to a unitless fraction.
  ([#19512](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19512))
- Fix `jetty.thread.queue.size` to use the `{job}` unit instead of `{thread}`.
  ([#19513](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19513))
- Fix Spring Boot Actuator metric endpoints when the OpenTelemetry Micrometer registry is part of a
  composite registry or cannot return metric values.
  ([#19515](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19515),
  [#19541](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19541))
- IPv6 addresses in `Host` headers are now parsed correctly, including bracketed ports.
  ([#19540](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19540))
- Fix Pulsar receive spans under legacy messaging semantic conventions to evaluate suppression against
  the extracted producer context when receive telemetry is disabled.
  ([#19592](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19592))
- Preserve Dubbo's `ClusterInvoker` type when capturing the consumer registry address.
  ([#19568](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19568))
- Stop warning about deprecated selector-based capture settings when the corresponding `.included`
  or `.excluded` replacement is also configured.
  ([#19571](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19571))
- Preserve the configured database name's original case in legacy `db.name` and stable
  `db.namespace` for R2DBC spans.
  ([#19615](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19615))
- Capture spans for explicit prepared queries in Vert.x SQL client so `PreparedStatement.query()`
  execution keeps the correct `db.system` and connection options.
  ([#19619](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19619))
- Fix Cassandra 3 `SimpleStatement` sanitization so bound values are detected and hidden in
  `db.statement`.
  ([#19620](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19620))
- Emit exception events and logs for failed JDBC `commit` and `rollback` operations.
  ([#19621](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19621))
- Clear JDBC batch telemetry state after `executeBatch()` and `executeLargeBatch()` so subsequent
  batch spans no longer report stale batch contents.
  ([#19622](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19622))
- Keep `server.address` and `server.port` for failed Cassandra 3 operations by extracting the
  coordinator from `CoordinatorException`.
  ([#19627](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19627))
- SQL query text is now sanitized with `db.system.name`, so double-quoted identifiers stay intact
  for databases that treat them as identifiers.
  ([#19632](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19632))
- Fix AWS Lambda `RequestHandler` instrumentation so `void`-returning `handleRequest` methods are
  handled correctly.
  ([#19714](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19714))

## Version 2.30.0 (2026-07-22)

This release targets the OpenTelemetry SDK 1.64.0.

Note that many artifacts have the `-alpha` suffix attached to their version
number, reflecting that they will continue to have breaking changes. Please see
[VERSIONING.md](https://github.com/open-telemetry/opentelemetry-java-instrumentation/blob/main/VERSIONING.md#opentelemetry-java-instrumentation-versioning)
for more details.

### ⚠️ Breaking changes to non-stable APIs

- Remove `ExperimentalInstrumentationModule#getModuleGroup()`. Built-in invokedynamic modules now
  share a single `InstrumentationModuleClassLoader`, and each extension is isolated in its own.
  ([#18859](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18859))
- Remove the deprecated `InstrumentationModule.isIndyModule()`; whether a module uses invokedynamic
  is now determined by the agent rather than declared per module.
  ([#19140](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19140))
- Remove deprecated query-related APIs from `SqlClientAttributesGetter`, `CassandraRequest`, and
  `Experimental`.
  ([#19165](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19165))
- Remove the deprecated `Enduser*` attribute-capturing APIs from the Spring Security 6.0 library;
  use the `User*` replacements instead.
  ([#19168](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19168))

### 🚫 Deprecations

- Deprecate only the Spring Boot starter `ConfigProperties` compatibility bean used with
  experimental declarative configuration, in favor of the new `ConfigProvider` bean; it will be
  removed in 3.0. The `ConfigProperties` bean remains supported for non-declarative configuration.
  ([#19175](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19175))
- Deprecate `DeclarativeConfigPropertiesBridge` and `DeclarativeConfigPropertiesBridgeBuilder`.
  Use `DeclarativeConfigProperties` directly or `DeclarativeConfigBridge` instead. Will be removed
  in 3.0.
  ([#19202](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19202))
- Deprecate `ConfigPropertiesBackedConfigProvider` in favor of `DeclarativeConfigBridge`. It will be
  removed in 2.31.0.
  ([#19220](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19220))

### 🌟 New javaagent instrumentation

- Add Javaagent instrumentation for HBase client 1.4.
  ([#19087](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19087))

### 🌟 New library instrumentation

- Add library instrumentation (`ThriftTelemetry`) for the Apache Thrift 0.13 async server.
  ([#19062](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19062))

### 📈 Enhancements

- Add async server tracing to the Apache Thrift 0.13 javaagent instrumentation; async server
  handlers were previously uninstrumented.
  ([#18994](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18994))
- Support `database=` as an alias for `databaseName` when extracting `db.name` from MSSQL JDBC
  URLs.
  ([#19029](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19029))
- Add batch-operation support to the experimental stable database semantic-convention opt-in
  (`otel.semconv-stability.opt-in=database`) across database instrumentations, including batch
  span names, `db.operation.batch.size` (including empty batches), and `db.query.summary`.
  ([#19034](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19034),
  [#19037](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19037),
  [#19054](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19054),
  [#19055](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19055),
  [#19056](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19056),
  [#19057](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19057),
  [#19143](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19143),
  [#19147](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19147),
  [#19161](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19161),
  [#19162](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19162),
  [#19164](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19164),
  [#19172](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19172),
  [#19189](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19189),
  [#19199](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19199))
- Add tracing for Lettuce 4.0 reactive commands, including exceptional completion and cancellation.
  ([#19071](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19071))
- Add the experimental Cassandra JMX metrics target system.
  ([#19080](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19080))
- Add experimental JFR-based `jvm.thread.virtual.pinned` and `jvm.thread.virtual.submit_failed`
  metrics for Java 19+ virtual threads; enable with
  `otel.instrumentation.runtime-telemetry.emit-experimental-jfr-metrics=true`.
  ([#19092](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19092))
- Capture custom object values passed to `PreparedStatement.setObject()` in query parameter
  attributes.
  ([#19093](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19093))
- `InstrumentationModule` now exposes `injectedClassNames()` and `exposedClassNames()` for indy
  instrumentations, so module authors no longer need `ExperimentalInstrumentationModule` for those
  helper-class declarations.
  ([#19142](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19142))
- Add `captureTemplate` and `captureArguments` options to the log4j, java-util-logging, and
  jboss-logmanager logging instrumentations, capturing the log message template and arguments as
  separate `log.body.template` / `log.body.parameters` attributes; logback already supported these
  options ([#15423](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15423)).
  ([#19154](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19154))
- Add `server.address` and `server.port` attributes to Redisson client spans.
  ([#19191](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19191))
- Add `server.address` and `server.port` attributes to Lettuce Redis client spans.
  ([#19192](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19192))
- Add `server.address` and `server.port` attributes to Rediscala client spans.
  ([#19193](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19193))
- Set `server.address` on registry-backed Dubbo client spans to the registry address plus the
  service target (`registry://host:port/interface:version:group`) and leave `server.port` unset,
  gated behind the stable rpc semconv opt-in (`otel.semconv-stability.opt-in=rpc`); the resolved
  provider host and port are kept under the default semconv.
  ([#17244](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17244),
  [#19285](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19285))

### 🛠️ Bug fixes

- Fix a spurious duplicate warning when the application logger bridge is installed multiple times
  during startup.
  ([#19088](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19088))
- Fix MySQL and MariaDB `db.connection_string` values so IPv6 hosts stay bracketed instead of
  becoming ambiguous.
  ([#19078](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19078))
- Fix multi-topic Pulsar consumers so the internal background receive no longer creates a spurious
  extra receive span.
  ([#19095](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19095))
- `SpringConfigProperties.getMap()` no longer evaluates map property values as SpEL expressions;
  non-special-cased map properties now parse as comma-delimited `key=value` pairs via the SDK's
  `DefaultConfigProperties`, so settings like `otel.instrumentation.common.peer-service-mapping`
  work without SpEL syntax.
  ([#19113](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19113))
- Fix JMS destination extraction so an unreadable destination now leaves
  `messaging.destination.name` unset instead of reporting it as `unknown`.
  ([#19115](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19115))
- Fix the JMX Metric Insight `jvm.class.loaded` and `jvm.class.unloaded` metrics to use counter
  instruments.
  ([#19141](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19141))

## Version 2.29.0 (2026-06-19)

This release targets the OpenTelemetry SDK 1.63.0.

Note that many artifacts have the `-alpha` suffix attached to their version
number, reflecting that they will continue to have breaking changes. Please see
[VERSIONING.md](https://github.com/open-telemetry/opentelemetry-java-instrumentation/blob/main/VERSIONING.md#opentelemetry-java-instrumentation-versioning)
for more details.

### ⚠️ Breaking changes to non-stable APIs

- Change the return type for `JmxTelemetry.start(...)` APIs.
  ([#18782](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18782))
- Experimental runtime package telemetry now emits `package.checksum_algorithm=SHA-256` and
  64-character `package.checksum` values instead of SHA1 checksums.
  ([#18846](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18846))

### 🚫 Deprecations

- Rename the common logging context keys to `otel.instrumentation.common.logging.trace-id-key`,
  `otel.instrumentation.common.logging.span-id-key`, and
  `otel.instrumentation.common.logging.trace-flags-key`, while keeping the old property names
  deprecated.
  ([#18851](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18851))
- Rename the `kafka-broker` and `kafka-connect` JMX target systems to
  `experimental-kafka-broker` and `experimental-kafka-connect`; the old names still work for now
  and log a warning.
  ([#18971](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18971))

### 🌟 New javaagent instrumentation

- Add SOFARPC 5.4 instrumentation that emits RPC client and server spans and metrics.
  ([#15589](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15589))
- Add Javaagent instrumentation for HBase client 2.0.0 through 2.5.0.
  ([#18253](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18253))

### 📈 Enhancements

- Add opt-in support for emitting HTTP request exceptions as log signals with
  `otel.semconv.exception.signal.preview=logs`.
  ([#16259](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16259))
- Add `opentelemetry-api-1.63` Javaagent instrumentation for OpenTelemetry API 1.63 and
  `opentelemetry-api-incubator` 1.63.
  ([#18911](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18911))
- Add `otel.semconv-stability.v3-preview` as a fallback for the declarative `v3_preview` semconv
  stability setting.
  ([#18936](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18936))
- Update the experimental stable database semantic-convention opt-in
  (`otel.semconv-stability.opt-in=database`) across database instrumentations, including span names
  and `db.*` attributes.
  ([#18808](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18808),
  [#18853](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18853),
  [#18920](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18920),
  [#18922](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18922),
  [#18926](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18926),
  [#18930](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18930),
  [#18970](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18970),
  [#18979](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18979),
  [#18980](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18980),
  [#18984](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18984),
  [#18985](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18985),
  [#18986](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18986),
  [#18987](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18987),
  [#18989](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18989),
  [#18990](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18990),
  [#18992](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18992),
  [#18993](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18993),
  [#19004](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19004),
  [#19005](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19005))
- Capture query text and parameterization for Cassandra batch statements.
  ([#18964](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18964))
- Keep `opentelemetry-api` and `opentelemetry-instrumentation-annotations` enabled under
  `otel.instrumentation.common.v3-preview` even when `default-enabled=false`.
  ([#18792](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18792))
- When `otel.instrumentation.common.v3-preview` is enabled, affected instrumentations emit `user.*`
  identity attributes instead of `enduser.*` ones.
  ([#18795](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18795))
- Disable Kafka client metrics by default when `otel.instrumentation.common.v3-preview=true`.
  ([#18828](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18828))
- Recognize Amazon Aurora DSQL and AWS wrapper JDBC URL prefixes when parsing JDBC connection
  metadata.
  ([#18831](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18831))
- Set instrumentation versions on emitted Meter scopes.
  ([#18866](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18866))
- Run `@WithSpan` instrumentation after other instrumentations so other advice can attach
  attributes to the active span.
  ([#18874](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18874))
- Emit database client failures as `db.client.operation.exception` logs when
  `otel.semconv.exception.signal.preview` is enabled.
  ([#18889](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18889))
- Emit RPC exceptions as log records when `otel.semconv.exception.signal.preview=logs` is enabled.
  ([#18890](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18890))
- Emit messaging exceptions as log records under `otel.semconv.exception.signal.preview`.
  ([#18891](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18891))
- Emit `faas.invocation.exception` log records for FaaS exceptions when
  `otel.semconv.exception.signal.preview=logs` is enabled.
  ([#18892](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18892))
- Emit `gen_ai.client.operation.exception` logs for OpenAI chat and embeddings failures when
  `otel.semconv.exception.signal.preview=logs` is enabled.
  ([#18893](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18893))
- Emit AWS SDK request failures as `rpc.client.call.exception` log records when
  `otel.semconv.exception.signal.preview=logs` is enabled.
  ([#18894](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18894))
- Declarative configuration now supports per-domain semantic-convention selection using
  `semconv.version`, `semconv.experimental`, and `semconv.dual_emit` settings.
  ([#18908](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18908))
- When `otel.instrumentation.common.v3-preview` is enabled, use
  `otel.semconv-stability.preview` instead of `otel.semconv-stability.opt-in` to opt in to the
  nonstable `service.peer` and `rpc` semantic conventions.
  ([#18914](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18914))
- Disable Kotlin coroutines `@WithSpan` instrumentation by default when
  `otel.instrumentation.common.v3-preview=true`.
  ([#18919](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18919))
- Use the summary-aware path in `SqlQueryAnalyzer.analyze()` when
  `otel.instrumentation.common.v3-preview` is enabled.
  ([#18921](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18921))
- When `otel.instrumentation.common.v3-preview` is enabled, deprecated JDBC/db sanitization config
  names are ignored in favor of `db.query_sanitization.enabled`.
  ([#18934](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18934))
- Include `jvm.gc.cause` on GC duration metrics when
  `otel.instrumentation.common.v3-preview` is enabled.
  ([#18967](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18967))
- Emit duration metrics for JDBC transaction operations `COMMIT` and `ROLLBACK`.
  ([#19003](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19003))
- Use a generated `InstrumentationVersion` class in OkHttp 3.0 instead of reading embedded
  version properties, avoiding Android StrictMode disk-read violations.
  ([#19006](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19006))
- Add thread details span attributes for declarative Spring starter configuration when
  `distribution.spring_starter.thread_details_enabled` is set.
  ([#19008](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19008))

### 🛠️ Bug fixes

- Preserve the current context for Redisson command execution futures so async operations continue
  the active trace.
  ([#18701](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18701))
- Stop the Pulsar agent from creating duplicate receive spans for multi-topic consumers.
  ([#18771](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18771))
- Fix a hang in Ktor client streaming requests so spans end promptly with Ktor 3.5.0.
  ([#18781](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18781))
- Fix a `Bedrock` `converseStream` `NullPointerException` when a tool call has empty arguments.
  ([#18783](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18783))
- Capture the Pulsar message ID earlier so producer spans can record it reliably.
  ([#18803](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18803))
- Fix SQLite JDBC statement and prepared-statement instrumentation so SQLite connections produce
  SQL spans and parameter capture.
  ([#18885](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18885))
- Fix Logback MDC declarative configuration keys so `otel.instrumentation/development.java.*`
  settings apply correctly.
  ([#18924](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18924))
- Fix SQL password sanitization for mixed-case DDL targets like `create table` and `alter table`.
  ([#18927](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18927))
- Logs emitted through async Log4j loggers now keep the application thread's OpenTelemetry `Context`
  instead of falling back to span-only recovery.
  ([#18937](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18937))
- Avoid instrumentation errors when loading `redis.clients.jedis.Jedis`, `BinaryJedis`, and
  `UnifiedJedis`.
  ([#19000](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19000))
- Run OpenSearch async callbacks with the request's parent context.
  ([#19027](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/19027))

## Version 2.28.1 (2026-05-20)

This release targets the OpenTelemetry SDK 1.62.0.

Note that many artifacts have the `-alpha` suffix attached to their version
number, reflecting that they will continue to have breaking changes. Please see
[VERSIONING.md](https://github.com/open-telemetry/opentelemetry-java-instrumentation/blob/main/VERSIONING.md#opentelemetry-java-instrumentation-versioning)
for more details.

### 🛠️ Bug fixes

- Fix javaagent startup failures when declarative configuration uses bundled contrib components,
  such as the rule-based routing sampler.
  ([#18813](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18813))

## Version 2.28.0 (2026-05-19)

This release targets the OpenTelemetry SDK 1.62.0.

Note that many artifacts have the `-alpha` suffix attached to their version
number, reflecting that they will continue to have breaking changes. Please see
[VERSIONING.md](https://github.com/open-telemetry/opentelemetry-java-instrumentation/blob/main/VERSIONING.md#opentelemetry-java-instrumentation-versioning)
for more details.

### ⚠️ Breaking changes to non-stable APIs

- Removed the obsolete internal `ClassInjector`/`ProxyInjectionBuilder` API used by the old
  `ExperimentalInstrumentationModule.injectClasses(ClassInjector)` path; use
  `ExperimentalInstrumentationModule.exposedClassNames()` instead.
  ([#18112](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18112))
- Removed previously deprecated non-stable API methods and the deprecated
  `opentelemetry-runtime-telemetry-java8` and `opentelemetry-runtime-telemetry-java17` library
  aliases.
  ([#18136](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18136))
- Removed the previously deprecated `captureEventName` library builder setting from the
  logback-appender-1.0 and log4j-appender-2.17 `OpenTelemetryAppender`, and the corresponding
  `otel.instrumentation.{logback-appender,log4j-appender,jboss-logmanager}.experimental.capture-event-name`
  javaagent properties. Use the `otel.event.name` key in MDC / context data / key-value pairs /
  Logstash markers / structured arguments instead.
  ([#18223](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18223))
- Removed previously deprecated experimental config properties
  `otel.instrumentation.http.client.experimental.redact-query-parameters` and
  `otel.instrumentation.common.experimental.db-sqlcommenter.enabled`; use
  `otel.instrumentation.sanitization.url.experimental.sensitive-query-parameters` and
  `otel.instrumentation.common.db.experimental.sqlcommenter.enabled` instead.
  ([#18229](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18229))
- Removed the deprecated `otel.instrumentation.servlet.experimental.add-trace-id-request-attribute`
  property; use `otel.instrumentation.servlet.experimental.trace-id-request-attribute.enabled`
  instead.
  ([#18237](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18237))
- Reshaped the ktor `Experimental` helper from a class with a `companion object` to a top-level
  `object`. Kotlin source callers (`Experimental.emitExperimentalTelemetry(...)`) are unaffected,
  but pre-compiled consumers must be recompiled against the new artifact.
  ([#18343](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18343))

### 🚫 Deprecations

- Deprecate `otel.instrumentation.jaxws-cxf-3.0.enabled` in favor of
  `otel.instrumentation.jaxws-2.0-cxf-3.0.enabled`, and
  `otel.instrumentation.jaxws-metro-2.2.enabled` in favor of
  `otel.instrumentation.jaxws-2.0-metro-2.2.enabled`.
  ([#18184](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18184))

### 🌟 New javaagent instrumentation

- Add Apache Thrift 0.13 instrumentation for RPC client and server spans and metrics.
  ([#18405](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18405))

### 🌟 New library instrumentation

- Add Apache Thrift 0.13 library instrumentation for RPC client and server spans and metrics.
  ([#18405](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18405))

### 📈 Enhancements

- Couchbase 3.1 javaagent instrumentation now emits the more conventional instrumentation
  scope name `io.opentelemetry.couchbase-3.1` instead of
  `io.opentelemetry.javaagent.couchbase-3.1` when `otel.instrumentation.common.v3-preview`
  is enabled.
  ([#18426](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18426))
- Wicket resource requests now use the resource reference class name in the server span name when
  `otel.instrumentation.common.v3-preview` is enabled.
  ([#18312](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18312),
  [#18775](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18775))
- Decide whether javaagent helper classes are injected into the application class loader or
  isolated based on the advice classes used by an instrumentation.
  ([#17815](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17815))
- Improve cgroup v2 container ID detection for Podman by supporting additional `mountinfo`
  layouts and warning when multiple candidate IDs are found.
  ([#18272](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18272))

### 🛠️ Bug fixes

- Fix Pekko HTTP and Tapir server route tracking so server span names and `http.route` preserve
  the most specific matched route across nested directives, exceptions, and timeouts; this may
  change span names and `http.route` values for affected routes.
  ([#16390](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16390))
- Fix context loss in Finagle HTTP instrumentation across Netty-to-Finagle request conversion and
  `twitter-util` Future/Promise asynchronous boundaries.
  ([#17867](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17867))
- Fix virtual-thread pinning caused by weak-map stale-entry cleanup running on virtual threads;
  cleanup now runs from the background thread instead.
  ([#18113](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18113))
- Avoid linking batch consumer spans to the ambient consumer span when records or messages have no
  propagation headers.
  ([#18154](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18154))
- Fix `resetOnEachOperator()` for Reactor 3.1 so it also removes the scheduler hook when
  instrumentation is disabled.
  ([#18258](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18258))
- End spans when RxJava 1.0 subscriptions throw synchronously.
  ([#18265](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18265))
- Fix Spring Boot service version auto-detection so `META-INF/build-info.properties` is read from
  the jar root instead of `BOOT-INF/classes/`.
  ([#18292](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18292))
- Clear the Netty `VirtualField` after finishing a response in the Netty 3.8 server instrumentation.
  ([#18358](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18358))
- Fix `JarDetails` to close `JarFile` handles while reading archives and embedded jars, preventing
  resource leaks during runtime telemetry collection.
  ([#18385](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18385))
- Fix a `NullPointerException` when converting an agent context without an associated application
  context to an application context.
  ([#18444](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18444))
- Fix Ktor server instrumentation to prevent OpenTelemetry context leaks caused by incomplete
  coroutine context restoration.
  ([#18456](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18456))
- Fix Vert.x sub-router `http.route` attributes by prepending the mount point to the relative
  route path; this may change server span names and `http.route` values for mounted sub-routes.
  ([#18462](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18462))
- Fix oshi metrics startup and RSS memory reporting with `oshi` 7.0.0.
  ([#18478](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18478))
- Fix Play MVC and Play WS instrumentation on Play 3.x applications.
  ([#18624](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18624))
- Record an error receive span when a wrapped Kafka consumer `poll()` fails.
  ([#18625](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18625))
- Fix weak-map cleanup during agent startup by starting `WeakConcurrentMapCleaner` before Byte
  Buddy installation.
  ([#18628](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18628))
- Fix indy instrumentation so it works with the security manager without recursive bootstrap
  failures.
  ([#18634](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18634))
- Avoid a deadlock in weak caches when stale entries are expunged during `computeIfAbsent`.
  ([#18635](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18635))
- Declarative config customizers now handle missing processor and detector lists without throwing
  `NullPointerException` during startup.
  ([#18641](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18641))
- Fix a race that could prevent HTTP server spans from ending correctly in Netty 3.8 and 4.0
  instrumentation.
  ([#18645](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18645))
- Avoid `NumberFormatException` when a JDBC URL port is null.
  ([#18708](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18708))
- Fix Vert.x `TaskQueue` and `OrderedExecutorFactory` task execution so span context propagates to
  queued runnables.
  ([#18709](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18709))
- Limit Redisson batch query text length to avoid oversized `db.statement` values for large batches.
  ([#18744](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18744))
- Fix SQL query sanitization so password clauses in SAP HANA administrative statements are redacted
  without redacting `password` identifiers.
  ([#18754](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18754))

## Version 2.27.0 (2026-04-21)

This release targets the OpenTelemetry SDK 1.61.0.

Note that many artifacts have the `-alpha` suffix attached to their version
number, reflecting that they will continue to have breaking changes. Please see
[VERSIONING.md](https://github.com/open-telemetry/opentelemetry-java-instrumentation/blob/main/VERSIONING.md#opentelemetry-java-instrumentation-versioning)
for more details.

### ⚠️ Breaking changes to non-stable APIs

- Make `AbstractKtorServerTelemetryBuilder.isOpenTelemetryInitialized()` protected (previously
  public).
  ([#17509](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17509))
- Replace `ExperimentalInstrumentationModule.injectClasses(ClassInjector)` with
  `exposedClassNames()` for exposing helper classes to the application class loader.
  ([#17765](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17765))
- Moved `WebApplicationContextInstrumentation` from the `spring-web` instrumentation module to
  `spring-webmvc`; users who disabled it via `otel.instrumentation.spring-web.enabled=false` must
  now use `otel.instrumentation.spring-webmvc.enabled=false`.
  ([#17856](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17856))

### 🚫 Deprecations

- Deprecated `KafkaTelemetryBuilder.setMessagingReceiveInstrumentationEnabled(boolean)` in favor of
  `setMessagingReceiveTelemetryEnabled(boolean)`.
  ([#17092](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17092))
- Deprecated GraphQL builder methods `setSanitizeQuery()` and `setAddOperationNameToSpanName()`, and
  deprecated config key `otel.instrumentation.graphql.add-operation-name-to-span-name.enabled` in
  favor of `setQuerySanitizationEnabled()`, `setOperationNameInSpanNameEnabled()`, and
  `otel.instrumentation.graphql.operation-name-in-span-name.enabled`.
  ([#17093](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17093))
- Deprecate `Experimental.setEnableSqlCommenter()` in JDBC and R2DBC instrumentation in favor of
  `Experimental.setSqlCommenterEnabled()`.
  ([#17094](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17094))
- Rename `otel.instrumentation.servlet.capture-request-parameters` to
  `otel.instrumentation.servlet.experimental.capture-request-parameters` and
  `otel.instrumentation.servlet.add-trace-id-request-attribute` to
  `otel.instrumentation.servlet.experimental.trace-id-request-attribute.enabled`; old property names
  are deprecated.
  ([#17113](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17113))
- Deprecated the declarative config name `statement_sanitizer` in favor of `query_sanitization`, and
  the declarative config group `common.database` in favor of `common.db`.
  ([#17116](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17116))
- Deprecated the GraphQL declarative config name `query_sanitizer` in favor of `query_sanitization`.
  ([#17455](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17455))
- Deprecated the DB query sanitization system property names
  `otel.instrumentation.common.db-statement-sanitizer.enabled`,
  `otel.instrumentation.jdbc.statement-sanitizer.enabled`,
  `otel.instrumentation.mongo.statement-sanitizer.enabled`, and
  `otel.instrumentation.r2dbc.statement-sanitizer.enabled` in favor of the corresponding
  `*.query-sanitization.enabled` names, deprecated
  `otel.instrumentation.common.experimental.db-sqlcommenter.enabled` in favor of
  `otel.instrumentation.common.db.experimental.sqlcommenter.enabled`, and deprecated
  `otel.instrumentation.graphql.query-sanitizer.enabled` in favor of
  `otel.instrumentation.graphql.query-sanitization.enabled`.
  ([#17464](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17464))
- Deprecate `InstrumentationModule.isIndyModule()`; indy mode is now determined by the agent
  distribution configuration instead of per-module overrides.
  ([#17713](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17713))

### 📈 Enhancements

- Remove `log4j.map_message.` prefix from MapMessage attributes when
  `otel.instrumentation.common.v3-preview` is enabled.
  ([#13871](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13871))
- Stop normalizing messaging header names (dash to underscore) when
  `otel.instrumentation.common.v3-preview` is enabled, so captured header attribute keys now
  preserve the original header name.
  ([#14554](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14554))
- Add `db.system.name` attribute to Vertx SQL client instrumentation when stable database semantic
  conventions are enabled (`otel.semconv-stability.opt-in=database`).
  ([#16254](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16254))
- JDBC instrumentation now supports the `db.system.name` attribute with stable semantic convention
  values (e.g., `postgresql`, `oracle.db`, `ibm.db2`, `sap.hana`) when stable database semantic
  conventions are enabled (`otel.semconv-stability.opt-in=database`).
  ([#16277](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16277))
- Add `otel.instrumentation.common.v3-preview` flag that enables upcoming 3.0 breaking changes
  early.
  ([#16459](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16459))
- Optimized log event MDC attribute mapping in jboss-logmanager, log4j, and logback appenders by
  pre-computing attribute keys at initialization.
  ([#16765](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16765))
- Add `messaging.kafka.bootstrap.servers` attribute to Kafka producer spans when
  `otel.instrumentation.kafka.experimental-span-attributes` is enabled.
  ([#17065](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17065))
- Disable servlet trace-id request attribute by default when
  `otel.instrumentation.common.v3-preview` is enabled.
  ([#17173](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17173))
- Disable thread details span processor (`otel.javaagent.add-thread-details`) by default when
  `otel.instrumentation.common.v3-preview` is enabled.
  ([#17215](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17215))
- Improved javaagent startup optimization by decomposing disjunction matchers, allowing more
  transformations to be skipped during class loading.
  ([#17227](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17227))
- Add stable `messaging.kafka.offset` attribute to Kafka instrumentation, gated behind
  `otel.semconv-stability.preview=messaging`.
  ([#17785](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17785))
- Preserve original casing of servlet request parameter names in attribute keys when
  `otel.instrumentation.common.v3-preview` is enabled.
  ([#17822](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17822))
- Replace reflective mutation of Byte Buddy's `AgentBuilder.Default.transformations` with a
  `ClassFileTransformer` hook, avoiding a JDK 26 JEP 500 warning about writing to a final field
  via reflection.
  ([#17824](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17824))
- Add javaagent bridging support for OpenTelemetry API 1.61 stable methods including
  `Tracer.isEnabled()`, metric instrument `isEnabled()`, and `Logger.setBody(Body)`.
  ([#17849](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17849))

### 🛠️ Bug fixes

- Fix `WebClientBeanPostProcessor` and `RestClientBeanPostProcessor` to avoid replacing
  user-customized builder beans when the OpenTelemetry tracing filter/interceptor is already
  registered.
  ([#15546](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15546))
- Fix memory leak where bridged observable metric callbacks were never closed when the
  application-side instrument was garbage collected.
  ([#16219](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16219))
- Fix Ktor server instrumentation leaking scope across requests due to `restoreThreadContext` not
  always being called by Ktor coroutine machinery.
  ([#16487](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16487))
- Add missing `schemaUrl` to servlet response instrumenter.
  ([#16560](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16560))
- Fix `OpenTelemetryContextDataProvider` calling `GlobalOpenTelemetry.get()` during class
  initialization, which could interfere with SDK setup ordering.
  ([#16638](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16638))
- Fix ZIO instrumentation destroying caller thread context on fiber suspend, which caused spans
  created after `unsafe.run` to lose their parent.
  ([#16647](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16647))
- Fix Spring Boot starter adding a duplicate OpenTelemetry logback appender when the appender is
  nested inside another appender.
  ([#16697](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16697))
- Fix bridging of `VALUE`-type attributes set via `AttributeKey.valueKey()` on spans and log records
  through the javaagent API bridge.
  ([#16750](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16750))
- Fix unsafe deserialization in RMI instrumentation that could lead to remote code execution
  ([CVE-2026-33701](https://github.com/open-telemetry/opentelemetry-java-instrumentation/security/advisories/GHSA-xw7x-h9fj-p2c7),
  [#16986](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16986),
  also released in 2.26.1)
- Fix boot loader class injection for `httpurlconnection`, `methods`, and `rmi` instrumentations to
  use `MethodHandles.Lookup` instead of unsafe fallback on JDK 23+.
  ([#17050](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17050))
- Fix runtime-telemetry to fall back to JMX metrics when `preferJfr` is enabled but JFR is not
  available.
  ([#17058](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17058))
- Fix `NullPointerException` in servlet instrumentation when response object is null during error
  handling.
  ([#17087](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17087))
- Limit sanitized Redis command length to 32 KB to prevent excessive memory usage from very large
  commands.
  ([#17139](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17139))
- Fix Apache Dubbo 2.7 instrumentation SPI resource path so that filters are properly discovered by
  Dubbo's extension loader.
  ([#17210](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17210))
- Log suppressed failures from Netty HTTP server response customization instead of swallowing
  them.
  ([#17220](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17220))
- Fix span leak on cancelled requests in Spring WebFlux server library instrumentation.
  ([#17222](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17222))
- Fix Kafka wrapped producer to respect `setPropagationEnabled(false)` and not inject trace context
  into message headers when propagation is disabled.
  ([#17231](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17231))
- Fix deadlock in `IgnoredClassLoadersMatcher` caused by `computeIfAbsent` holding a lock while
  calling `loadClass`.
  ([#17241](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17241))
- Fix Pulsar consumer instrumentation failing to instrument message listeners in newer Pulsar client
  versions where `triggerListener` was refactored into a lambda.
  ([#17405](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17405))
- Fix Kafka producer wrapper silently dropping context propagation when `ProducerRecord` headers are
  read-only (e.g. when a record is sent a second time).
  ([#17530](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17530))
- Fix `NullPointerException` in Undertow instrumentation when the active-handlers context key is
  absent.
  ([#17559](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17559))
- Fix `HttpServerResponseCustomizer` error isolation so that a failing customizer no longer prevents
  subsequent customizers from running.
  ([#17617](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17617))
- Fix `rocketmq-client-4.8` instrumentation not recording spans for ONEWAY messages.
  ([#17656](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17656))
- Fix internal application logger not activating when `otel.instrumentation.common.default-enabled`
  is set to `false`.
  ([#17657](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17657))
- Fix floating-point precision issue when converting Micrometer timer histogram bucket boundaries
  from nanoseconds to the target time unit.
  ([#17715](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17715))
- Fix `ClassNotFoundException` in `MicrometerBridgeAutoConfiguration` when Spring Boot Actuator
  metrics module is not on the classpath in Spring Boot 4.
  ([#17723](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17723))
- Align RMI context propagation limits with Tomcat defaults, reducing max entries from 1000 to 100
  and adding an 8 KB total size limit to prevent excessively large payloads.
  ([#17870](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/17870))
- Fix runtime-telemetry unconditionally enabling experimental JFR-based metrics when
  `otel.instrumentation.runtime-telemetry.emit-experimental-metrics=true`, which could impose
  unwanted JFR recording overhead on users who only wanted the JMX-based experimental metrics.
  JFR-based experimental metrics are now gated by a separate
  `otel.instrumentation.runtime-telemetry.emit-experimental-jfr-metrics` property.
  ([#18110](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/18110))

## Version 2.26.1 (2026-03-23)

### 🔒 Security fixes

- Fix unsafe deserialization in RMI instrumentation that could lead to remote code execution
  ([CVE-2026-33701](https://github.com/open-telemetry/opentelemetry-java-instrumentation/security/advisories/GHSA-xw7x-h9fj-p2c7),
  [#16979](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16979))

## Version 2.26.0 (2026-03-14)

### ⚠️ Breaking changes to non-stable APIs

- Remove deprecated AWS Lambda v2.2 wrappers and `forceFlush(int, TimeUnit)` overload
  ([#16170](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16170))
- Remove deprecated HTTP client/server methods
  ([#16167](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16167))
- Remove deprecated database instrumentation methods and classes
  ([#16164](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16164))
- Remove deprecated peer-service mapping APIs
  ([#16165](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16165))
- Make runtime-telemetry deprecated classes now internal
  ([#16173](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16173))
- Remove `AttributesExtractorUtil`
  ([#16152](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16152))
- Remove marker interface from `SqlClientAttributesGetter`
  ([#16205](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16205))
- Merge network/server getter methods into DB attribute getters
  ([#16264](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16264),
  [#16268](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16268))
- Rename SQL sanitizer classes to SQL analyzer
  ([#16269](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16269))
- Rename internal common module packages to follow new naming convention
  ([#16284](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16284),
  [#16308](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16308),
  [#16327](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16327),
  [#16341](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16341),
  [#16373](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16373))

### 🚫 Deprecations

- Deprecated individual runtime-telemetry module classes in favor of unified module
  ([#16087](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16087))
- Deprecated old HTTP server query parameter methods in favor of sensitive query param handling
  ([#16097](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16097))
- Deprecated old RPC attributes getter methods in favor of new ones supporting stable semantic
  conventions
  ([#16130](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16130))
- Deprecated old ClickHouse instrumentation methods as part of simplification
  ([#16206](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16206))
- Deprecated old R2DBC methods in favor of ones supporting `db.system.name`
  ([#16251](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16251))
- Deprecated old `DbClientAttributesGetter` methods; added `getErrorType()` with implementations
  ([#16276](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16276))
- Deprecated old RPC metrics methods in favor of ones supporting stable semantic conventions
  ([#16298](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16298))
- Deprecated old `DbClientAttributesGetter` methods; added `getDbName()` to better support
  old/stable semconv split
  ([#16318](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16318))

### 📈 Enhancements

- Add server address and port attributes for Spymemcached
  ([#15242](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15242))
- Add Kafka Connect as a built-in JMX metrics target
  ([#15561](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15561))
- Convert Lettuce instrumentation to use `Instrumenter`
  ([#15838](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15838))
- OpenSearch Java client: capture sanitized search query bodies
  ([#15634](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15634))
- Apply stable semantic conventions to Camel JMX metrics
  ([#16088](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16088))
- Add `jvm.file_descriptor.limit` metric
  ([#16174](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16174))
- Run gRPC client callbacks with parent context
  ([#16175](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16175))
- SQL summary: handle `EXPLAIN` statements
  ([#16184](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16184))
- Simplify InfluxDB instrumentation
  ([#16207](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16207))
- Update histogram buckets for `db.client.operation.duration`
  ([#16222](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16222))
- SQL summary: support Oracle dblink syntax
  ([#16230](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16230))
- Add instrumentation for ZIO HTTP server route
  ([#16232](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16232))
- Remove network attributes under database stable semconv flag
  ([#16257](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16257))
- Support Javalin 7
  ([#16261](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16261))
- gRPC: initial stable semconv support
  ([#16304](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16304))
- Populate `os.version` resource attribute
  ([#16311](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16311))
- Camel: don't emit db spans under stable semconv
  ([#16275](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16275))
- Dubbo: stable semconv support
  ([#16352](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16352))
- Update the OpenTelemetry SDK version to 1.60.0
  ([#16407](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16407))
- Use new stable `LogRecordBuilder.setException()`
  ([#16423](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16423))
- Configure `semconv-stability.opt-in` with declarative config API
  ([#16443](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16443))
- Support `otel.event.name`
  ([#16220](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16220))

### 🛠️ Bug fixes

- SQL sanitizer now treats double-quoted fragments as string literals by default
  ([#15582](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15582))
- Clear recorded exception when request completes
  ([#16138](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16138))
- Clear URL connection state after ending span
  ([#16155](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16155))
- Fix Spring declarative config with environment variable substitution
  ([#15775](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15775))
- Fix Ktor server send pipeline error handling
  ([#16192](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16192))
- Logging appenders: `KeyValue` attributes should take priority over MDC
  ([#16239](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16239))
- Create new `PekkoRouteHolder` for each request
  ([#16258](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16258))
- Tomcat JMX: ignore negative thread and session limits
  ([#16355](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16355))
- `server.port` is required on HTTP client spans
  ([#16388](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16388))
- Fix Ktor server instrumentation resolving peer address
  ([#16392](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16392))
- Fix class cast exception in servlet instrumentation
  ([#16403](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16403))
- Fix empty response body on Jetty HttpClient 9.4.24–9.4.43
  ([#16406](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16406))

## Version 2.25.0 (2026-02-13)

### ⚠️ Breaking changes to non-stable APIs

- Make Netty 4.1 library public API self-contained
  ([#15981](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15981))
- Remove previously deprecated methods
  ([#15892](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15892),
  [#15929](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15929),
  [#15943](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15943),
  [#15944](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15944),
  [#15945](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15945))

### 🚫 Deprecations

- Deprecated `getDelegate()`, `request()`, `channel()`, `remoteAddress()` in HTTP client request
  wrapper classes in favor of `getRequest()`, `getChannel()`, `getRemoteAddress()` for consistency
  ([#15942](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15942))
- Deprecated `NettyClientTelemetry.setChannelContext()` in favor of `setParentContext()`
  ([#16010](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16010))
- Deprecated `new*` methods in favor of `create*` methods in Armeria and Jetty client
  instrumentation (e.g., `newDecorator()` → `createDecorator()`,
  `newHttpClient()` → `createHttpClient()`)
  ([#16009](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16009))
- Deprecated `NettyServerTelemetry.createResponseHandler()` and `createCombinedHandler()` overloads
  that expose internal classes
  ([#16011](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16011))
- Deprecated `RatpackServerTelemetry.getHandler()`, `getExecInterceptor()`, and
  `getExecInitializer()` in favor of `createHandler()`, `createExecInterceptor()`, and
  `createExecInitializer()`
  ([#16013](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16013))
- Deprecated `setPeerService()` in HTTP, gRPC, Dubbo, and Armeria instrumentation builders in favor
  of `addAttributesExtractor()`
  ([#16059](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16059))
- Deprecated `RpcAttributesGetter.getMethod()` in favor of `getRpcMethod()` to support stable RPC
  semantic conventions
  ([#16121](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16121))
- Deprecated `PeerServiceResolver`, `PeerServiceAttributesExtractor`, and
  `HttpClientPeerServiceAttributesExtractor` in favor of renamed classes `ServicePeerResolver`,
  `ServicePeerAttributesExtractor`, and `HttpClientServicePeerAttributesExtractor`
  ([#16071](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16071))
- Deprecated `setStatementSanitizationEnabled()` in favor of `setQuerySanitizationEnabled()` across
  database instrumentation builders (Cassandra, JDBC, Lettuce, Mongo, R2DBC)
  ([#16133](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16133))
- Deprecated individual runtime metric classes (`Classes`, `Cpu`, `GarbageCollector`,
  `MemoryPools`, `Threads`) in favor of `RuntimeMetrics`
  ([#16064](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16064))
- Deprecated `SqlStatementInfo` in favor of `SqlQuery`, and `SqlStatementSanitizer` in favor of
  `SqlQuerySanitizer`
  ([#16074](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16074))

### 🌟 New library instrumentation

- Servlet 5
  ([#16033](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16033))

### 📈 Enhancements

- Logback appender: add declarative config support
  ([#15813](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15813))
- OkHttp: avoid weak reference in library instrumentation
  ([#15977](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15977))
- HTTP clients: Enable query redaction by default in library instrumentations
  ([#16096](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16096))
- HttpURLConnection: mark as early instrumentation to ensure virtual fields are used
  ([#16142](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16142))

### 🛠️ Bug fixes

- Dropwizard metrics: Sanitize names where needed to comply with OpenTelemetry requirements
  ([#15954](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15954))
- Instrumentation API incubator: Fix span key mapping for MESSAGING_CONSUMER_PROCESS
  ([#16001](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16001))
- Couchbase: Fix local address occasionally missing
  ([#16035](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16035))
- Internal logging: Map jul config level to debug instead of info
  ([#16141](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/16141))

## Version 2.24.0 (2026-01-17)

### ⚠️ Breaking Changes

- Remove support for previously deprecated property
  `otel.instrumentation.logback-appender.experimental.capture-logstash-attributes`
  ([#15722](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15722))
- Remove deprecated methods from HTTP library instrumentations
  ([#15802](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15802))

### 🚫 Deprecations

- JMX Metrics: Deprecated `addClassPathRules` and `addCustomRules` methods in
  `JmxTelemetryBuilder`, and moved non-public classes to an internal package
  ([#15658](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15658))
- Deprecated `setMessagingReceiveInstrumentationEnabled` in favor of
  `setMessagingReceiveTelemetryEnabled` to match config property name
  ([#15668](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15668))
- Deprecated database client attribute getter methods `getDbSystem()` and `getResponseStatus()`
  in favor of `getDbSystemName()` and `getResponseStatusCode()` to align with stable semantic
  conventions
  ([#15696](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15696))
- Deprecated `setCapturedRequestParameters()` in Servlet library instrumentation in favor of
  `Experimental.setCapturedRequestParameters()` as request parameter capture is experimental
  ([#15826](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15826))
- Deprecated `getHttpClient()`, `setHttpClientTransport()`, and `setSslContextFactory()` in Jetty
  client instrumentation in favor of new builder-style methods `newHttpClient()`,
  `newHttpClient(SslContextFactory)`, and `newHttpClient(HttpClientTransport, SslContextFactory)`
  ([#15827](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15827))
- Deprecate Netty experimental method that is still in public API
  ([#15828](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15828))
- Deprecated `newHttpClient()` in favor of `wrap()` in Java HTTP Client instrumentation for
  consistency with naming conventions across library instrumentations
  ([#15829](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15829))
- Deprecated `new*` methods in favor of `create*` methods across multiple instrumentation libraries
  for consistency (e.g., `newHttpClient()` → `createHttpClient()`, `newInterceptor()` →
  `createInterceptor()`)
  ([#15832](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15832))
- Deprecated methods in `SqlStatementInfo` and `MultiQuery` in favor of methods using stable
  semantic convention terminology: `getFullStatement()` → `getQueryText()`, `getOperation()` →
  `getOperationName()`, and `getStatements()` → `getQueryTexts()`
  ([#15833](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15833))
- Deprecated database getter methods in favor of methods using stable semantic convention
  terminology: `getResponseStatusCode()` → `getDbResponseStatusCode()`, `getBatchSize()` →
  `getDbOperationBatchSize()`, and `getQueryParameters()` → `getDbQueryParameters()`
  ([#15859](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15859))

### 📈 Enhancements

- Spring Boot starter: add support for
  `otel.instrumentation.logback-appender.experimental.capture-template`
  ([#15649](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15649))
- Spring Boot Starter: Support Spring Boot 4 RestClient
  ([#15684](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15684))
- Improve support for experimental declarative configuration
  ([#15656](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15656),
  [#15688](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15688),
  [#15697](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15697),
  [#15698](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15698),
  [#15704](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15704),
  [#15707](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15707),
  [#15713](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15713),
  [#15714](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15714),
  [#15722](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15722),
  [#15727](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15727),
  [#15732](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15732),
  [#15733](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15733),
  [#15734](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15734),
  [#15735](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15735),
  [#15740](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15740),
  [#15741](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15741),
  [#15742](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15742),
  [#15752](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15752),
  [#15756](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15756),
  [#15787](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15787),
  [#15791](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15791),
  [#15792](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15792),
  [#15841](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15841),
  [#15856](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15856))
- AWS Bedrock: support model IDs with regional prefixes (e.g., `us.`, `global.`) for
  inference profiles
  ([#15751](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15751))
- Redis: Improve sanitization for ACL command
  ([#15797](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15797))
- Ktor and Netty library instrumentations: Add `setSpanNameExtractorCustomizer`
  ([#15825](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15825))
- Support more of stable database semconv under opt-in flag
  ([#15836](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15836),
  [#15854](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15854))
- Move `SpanStatusExtractor.extract()` before `OperationListener.onEnd()` in `Instrumenter`
  ([#15844](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15844))

### 🛠️ Bug fixes

- Servlet library instrumentation: fix capturing `enduser.id`
  ([#15858](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15858))
- Fix agent startup failing on read-only filesystem
  ([#15682](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15682))

## Version 2.23.0 (2025-12-13)

### ⚠️ Breaking Changes

- ActiveMQ Classic JMX metrics: rename attributes and metrics to align
  with semantic conventions (see PR description for specifics)
  ([#14996](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14996))
- Library instrumentation: remove previously deprecated methods from telemetry builders
  ([#15324](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15324))
- Logback: `captureArguments` no longer captures message template, use `captureTemplate`
  ([#15423](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15423))
- Play: disable controller spans by default,
  re-enable with `otel.instrumentation.common.experimental.controller-telemetry.enabled=true`
  ([#15604](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15604))

### 🚫 Deprecations

- Library instrumentation: deprecate `setSpanNameExtractor()` and `setStatusExtractor()`
  in favor of `setSpanNameExtractorCustomizer()` and `setStatusExtractorCustomizer()`
  ([#15529](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15529))

### 🌟 New javaagent instrumentation

- Apache ElasticJob
  ([#14933](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14933))

### 🌟 New library instrumentation

- Apache Iceberg
  ([#15114](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15114))
- Servlets
  ([#15473](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15473))

### 📈 Enhancements

- Spring starter: add declarative config logging exporter
  ([#14917](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14917))
- Failsafe: add support for `RetryPolicy`
  ([#15255](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15255),
  [#15537](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15537))
- GraphQL: add option to disable capturing query documents
  ([#15384](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15384))
- JMX metrics: allow any classpath resource path in rules
  ([#15413](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15413))
- Spring Boot actuator autoconfigure: support Spring Boot 4
  ([#15433](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15433))
- Spring JMS: support Spring Boot 4
  ([#15434](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15434))
- Spring starter: support Spring Boot 4
  ([#15459](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15459))
- Lettuce: support custom `ClientResources`
  ([#15470](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15470))
- Lettuce: add reactor-core compatibility checker
  ([#15472](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15472))
- Servlet: propagate context explicitly for async runnables
  ([#15476](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15476))
- Servlet: always add `trace_id` and `span_id` attributes to requests
  ([#15485](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15485))
- Pekko HTTP: separate route instrumentation from HTTP server instrumentation
  ([#15499](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15499))
- MongoDB: emit versioned scope name
  ([#15500](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15500))
- Spring WebFlux: support Spring Boot 4
  ([#15502](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15502),
  [#15574](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15574))
- Spring WebMVC: support Spring Boot 4
  ([#15525](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15525))
- Spring Cloud Gateway: support Spring Boot 4
  ([#15540](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15540))
- Spring starter: add missing Kafka configuration options
  ([#15592](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15592))
- OpenTelemetry API interop: support new GlobalOpenTelemetry methods introduced in 1.57
  ([#15620](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15620))

### 🛠️ Bug fixes

- Spring Web/WebFlux: restore GraalVM native-image compatibility
  ([#15306](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15306))
- Spring Kafka: end span in `afterRecord` callback
  ([#15367](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15367))
- Spring starter: fix environment variable overrides for array properties in declarative config
  ([#15424](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15424))
- Ktor: prevent double `end()` calls in `KtorServerTelemetry`
  ([#15452](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15452))
- OpenTelemetry API interop: fix null handling in `ExtendedOpenTelemetry` declarative config
  ([#15478](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15478))
- Akka HTTP: fix `http.route` attribute capture and span naming
  ([#15504](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15504))
- Extensions: fix SPI loading for `InstrumenterCustomizerProvider` and related classes
  ([#15538](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15538))
- Sanitize sql statements that may contain unquoted passwords
  ([#15607](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15607))

## Version 2.22.0 (2025-11-20)

### ⚠️ Breaking Changes

- AWS SDK 2.x attributes updated to align with semantic conventions
  ([#15028](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15028))
  - The following attributes have been renamed:
    - `aws.bucket.name` (S3) → `aws.s3.bucket`
    - `aws.queue.url` (SQS) → `aws.sqs.queue.url`
    - `aws.stream.name` (Kinesis) → `aws.kinesis.stream_name`
    - `aws.table.name` (DynamoDB) → `aws.dynamodb.table_names`
    - `aws.dynamodb.provisioned_throughput.read_capacity_units` → `aws.dynamodb.provisioned_read_capacity` (type changed from long to double)
    - `aws.dynamodb.provisioned_throughput.write_capacity_units` → `aws.dynamodb.provisioned_write_capacity` (type changed from long to double)
    - `aws.dynamodb.exclusive_start_table_name` → `aws.dynamodb.exclusive_start_table`
    - `aws.dynamodb.projection_expression` → `aws.dynamodb.projection`
    - `aws.dynamodb.scan_index_forward` → `aws.dynamodb.scan_forward`
  - The following attribute types have changed:
    - `aws.dynamodb.table_names`: string → string[]
    - `aws.dynamodb.consumed_capacity`: string → string[]
    - `aws.dynamodb.global_secondary_indexes`: string → string[]
    - `aws.dynamodb.local_secondary_indexes`: string → string[]
    - `aws.dynamodb.consistent_read`: string → boolean
    - `aws.dynamodb.table_count`: string → long
    - `aws.dynamodb.limit`: string → long
    - `aws.dynamodb.attributes_to_get`: string → string[]
    - `aws.dynamodb.segment`: string → long
    - `aws.dynamodb.total_segments`: string → long
    - `aws.dynamodb.count`: string → long
    - `aws.dynamodb.scanned_count`: string → long
  - The following attributes are no longer emitted by default but can be enabled with
    `otel.instrumentation.aws-sdk.experimental-span-attributes=true`:
    - `aws.queue.name` (SQS)
    - `aws.lambda.function.name` (Lambda)
    - `aws.lambda.function.arn` (Lambda)
- JDBC library data source instrumentation now disabled by default
  ([#15074](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15074))
- JMX state metrics unit changed from empty string to `1` to align with semantic conventions
  ([#15093](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15093))
- AWS SDK 1.x attributes updated to align with semantic conventions
  ([#15094](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15094))
  - Only affects users with `otel.instrumentation.aws-sdk.experimental-span-attributes=true`
  - The following attributes have been renamed and are now emitted by default (no experimental flag required):
    - `aws.bucket.name` (S3) → `aws.s3.bucket`
    - `aws.queue.url` (SQS) → `aws.sqs.queue.url`
    - `aws.stream.name` (Kinesis) → `aws.kinesis.stream_name`
    - `aws.table.name` (DynamoDB) → `aws.dynamodb.table_names`
- Finatra controller spans now disabled by default to match other controller spans
  ([#15118](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15118))
- Netty HTTP request wrapper class renamed from HttpRequestAndChannel to NettyRequest
  ([#15247](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15247))
- JSP compile spans now disabled by default to match other view spans
  ([#15261](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15261))

### 🚫 Deprecations

- TracingConsumerInterceptor and TracingProducerInterceptor deprecated in favor of new configurable interceptors
  ([#14929](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14929))
- Various builder methods updated to use UnaryOperator<X> instead of Function<X, X>
  ([#15101](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15101))
- DbClientCommonAttributesGetter deprecated in favor of DbClientAttributesGetter
  ([#15139](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15139))

### 🌟 New javaagent instrumentation

- Add JFinal instrumentation
  ([#15216](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15216))

### 📈 Enhancements

- Avoid Unsafe usage on Java 23+
  ([#14855](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14855),
  [#15091](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15091))
- Update Azure SDK instrumentation so `az.namespace` can be used for sampling
  ([#15068](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15068))
- Spring Boot Starter: Add cache to reduce environment variable lookups
  ([#15132](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15132))
- HTTP instrumentations now emit semantic convention schema URL
  ([#15144](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15144))
- Added instrumentation support for AsyncHttpClient version 1.8
  ([#15195](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15195))
- Instrumenter customizer now receives instrumentation type
  ([#15227](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15227))
- Added support for Spring Framework 7.0
  ([#15287](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15287),
  [#15299](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15299),
  [#15301](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15301),
  [#15304](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15304),
  [#15311](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15311),
  [#15362](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15362),
  [#15371](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15371))
- Added span status customizer to incubating InstrumenterCustomizer API
  ([#15288](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15288))
- Added configuration options for sqlcommenter
  ([#15169](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15169))
- GraphQL instrumentation now records data fetcher errors
  ([#15289](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15289))
- Add http client url template customizer
  ([#15217](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15217))
- Introduce idiomatic `JmxTelemetry` API for JMX metrics library
  ([#15220](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15220))
- Add instrumentation for OpenTelemetry API incubator's `ExtendedOpenTelemetry`
  ([#15178](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15178))

### 🛠️ Bug fixes

- Fix missing `peer.service` in Netty HTTP spans
  ([#14963](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14963))
- Fix Couchbase span kind to be `CLIENT` instead of `INTERNAL`
  ([#14995](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14995))
- Link attributes are now bridged to the Java agent when using OpenTelemetry API
  ([#15143](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15143))
- Potential race condition in JFR runtime metrics initialization fixed
  ([#15231](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15231))
- Regression fixed related to context propagation when using Spring `@EnableAsync`
  ([#15249](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15249))
- Declarative configuration now uses snake_case for distro resource provider attribute name
  ([#15260](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15260))
- Logback appender fixed to capture Logstash `StructuredArguments.entries()`
  ([#15341](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15341))
- Fix context propagation in Spring WebFlux 7.0 client reactive callbacks
  ([#15336](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15336))

## Version 2.21.0 (2025-10-17)

## ⚠️ Breaking Changes

- Hadoop JMX metrics have been renamed to align with semantic conventions.
  If you are using Hadoop JMX metrics, you will need to update your dashboards and alerts.
  ([#14411](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14411))
- Lettuce 5.1 instrumentation now aligns with other instrumentations and no longer sets the
  span status description.
  ([#14886](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14886))

## 🚫 Deprecations

- The following Logback appender configuration properties have been renamed for clarity.
  The old property names have been deprecated and will be removed in a future release:
  - Java agent: `otel.instrumentation.logback-appender.experimental.capture-logstash-attributes` →
    `otel.instrumentation.logback-appender.experimental.capture-logstash-marker-attributes`
  - Spring Boot starter`otel.instrumentation.logback-appender.experimental.capture-logstash-markers` →
    `otel.instrumentation.logback-appender.experimental.capture-logstash-marker-attributes`
  - Logback appender configuration property: `captureLogstashAttributes` → `captureLogstashMarkerAttributes`
  - Logback appender API: `setCaptureLogstashAttributes()` → `setCaptureLogstashMarkerAttributes()`
    ([#14959](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14959))

### 🌟 New javaagent instrumentation

- Add Helidon instrumentation
  ([#13776](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13776))
- Add NATS instrumentation
  ([#13999](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13999))
- OpenSearch Transport v3.0 Implementation
  ([#14823](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14823))
- Add Kafka Connect API instrumentation
  ([#14478](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14478))

### 🌟 New library instrumentation

- Add Helidon Instrumentation
  ([#13776](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13776))
- Add NATS instrumentation
  ([#13999](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13999))
- [Failsafe](https://failsafe.dev/) 3.0 instrumentation introduced
  ([#14057](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14057))

### 📈 Enhancements

- Add experimental sqlcommenter support for JDBC and R2DBC
  ([#13714](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13714))
- Align Hadoop JMX metrics with semantic conventions
  ([#14411](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14411))
- Introduce experimental API for operation attributes to be passed only to OperationListeners
  ([#14590](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14590))
- Add span logging support for declarative configuration
  ([#14591](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14591))
- Add span logging support for Spring Boot starter
  ([#14594](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14594))
- Support capturing event names in logback, log4j, and jboss-logmanager appenders
  ([#14649](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14649))
- Include contrib sampler in java agent, e.g. for filtering health check endpoints
  ([#14677](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14677))
- Collect RPC metrics in Apache Dubbo instrumentation
  ([#14690](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14690))
- Add experimental option to disable noisy `redis.encode` span events in Lettuce instrumentation
  ([#14750](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14750))
- Support ListIterator in Kafka consumer instrumentation for Spark Structured Streaming
  ([#14757](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14757))
- Exclude wrapper classes in JDBC instrumentation
  ([#14760](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14760))
- Support JDBC URL parsing for OceanBase, PolarDB, and Lindorm databases
  ([#14790](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14790))
- Support context propagation in Guava AsyncEventBus
  ([#14791](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14791))
- Make `db.statement` attribute available during sampling in Lettuce instrumentation
  ([#14856](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14856))
- Add `code.namespace` and `code.function` attributes to Vaadin controller spans
  ([#14882](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14882))
- Add `code.namespace` and `code.function` attributes to Grails controller spans
  ([#14885](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14885))
- Support Hibernate 7.2.0.CR1
  ([#14921](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14921))
- Support capturing Logstash StructuredArguments as log record attributes
  ([#14959](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14959))
- Add gRPC request/response size metrics
  ([#14342](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14342))

### 🛠️ Bug fixes

- Fix datasource instrumentation to support connection pools like Druid
  ([#14602](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14602))
- Fix Java HTTP client instrumentation to properly propagate request cancellation
  ([#14747](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14747))
- Fix Reactor Netty HTTP client instrumentation to handle IllegalStateException
  ([#14778](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14778))
- Fix executor context propagation when a stateless lambda instance is passed multiple times
  ([#14841](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14841))
- Remove span status description from Lettuce 5.1 instrumentation
  ([#14886](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14886))
- Fix Spring Boot autoconfiguration ordering for micrometer bridge
  ([#15011](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/15011))

## Version 2.20.1 (2025-09-22)

### 🛠️ Bug fixes

- Backport: Update the OpenTelemetry SDK version to 1.54.1
  ([#14720](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14720))

## Version 2.20.0 (2025-09-13)

### Migration notes

- The configuration option used to enable traces generated by the `dropwizard-views` instrumentation has changed from `otel.instrumentation.common.experimental.controller-telemetry.enabled` to `otel.instrumentation.common.experimental.view-telemetry.enabled`
  ([#14475](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14475))
- Deprecated (and `-alpha`) SpanNames class was removed
  ([#14582](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14582))

### 🌟 New javaagent instrumentation

- Add ClickHouse client v2 instrumentation
  ([#14501](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14501))

### 📈 Enhancements

- Add code attributes for log4j1
  ([#13947](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13947))
- Add headers capture feature to Kafka 2.6 interceptors
  ([#14290](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14290))
- Support custom exception handling from logger instrumentation
  ([#14493](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14493))
- Add call depth check to executor instrumentation
  ([#14546](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14546))
- Add Spring starter thread details support
  ([#14449](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14449))
- Let AWS Lambda SQS handlers report partial batch failures
  ([#14468](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14468))
- Instrument instrumentation suppression API
  ([#14565](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14565))
- Declarative config: update file version support
  ([#14593](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14593))
- Add `url.template` support to Spring 6 RestTemplate
  ([#14612](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14612))
- Declarative config: add missing resource providers
  ([#14222](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14222))
- Declarative config: map common-enabled property
  ([#14589](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14589))

### 🛠️ Bug fixes

- Fix non-lowercase messaging headers capture
  ([#14479](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14479))
- Fix JUL logger methods parameter mismatch
  ([#14531](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14531))
- Fix a test failure with latest Mongo release
  ([#14642](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14642))

### 🧰 Tooling

- Add constructor to AgentClassLoader for custom parent ClassLoader
  ([#14480](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14480))
- Declarative config: make bridge usable by Spring starter and contrib
  ([#14497](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14497),
  [#14548](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14548))
- Reduce log level for main jar detection
  ([#14528](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14528))

## Version 2.19.0 (2025-08-17)

### 📈 Enhancements

- Align WildFly metrics with semantic conventions
  ([#14208](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14208))
- Add streaming chat instrumentation for OpenAI SDK
  ([#14271](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14271))
- Add OpenAI async client instrumentation support
  ([#14322](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14322))
- Add embeddings instrumentation for OpenAI client
  ([#14353](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14353))
- Support OpenAI 3.0
  ([#14423](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14423))

### 🛠️ Bug fixes

- Fix OpenTelemetryDataSource error when refresh configuration
  ([#14255](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14255))
- Fix NPE when consuming Kafka messages with null headers
  ([#14332](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14332))
- Fix RxJava context propagation for ObservableFromCallable
  ([#14393](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14393))
- Avoid test failures on Spring Boot 4-m1
  ([#14420](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14420))

### 🧰 Tooling

- Add support for extensions in attributesExtractors, contextCustomizers, operationListeners and spanNameExtractor
  ([#13917](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13917))
- Add declarative config early initialization and property mapping support
  ([#14184](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14184))
- Add consistent exclusion of boot libraries
  ([#14306](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14306))
- Build smoke-test-fake-backend Docker image for ARM64 architecture
  ([#14387](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14387))
- Implement all JUL Logger methods in PatchLogger
  ([#14409](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14409))

## Version 2.18.1 (2025-07-21)

### 🛠️ Bug fixes

- Backport: Shade new `io.opentelemetry.common` package in the bootstrap class loader
  ([#14283](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14283))

## Version 2.18.0 (2025-07-17)

### 🌟 New javaagent instrumentation

- Add initial instrumentation for OpenAI client
  ([#14221](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14221))

### 🌟 New library instrumentation

- Add initial instrumentation for OpenAI client
  ([#14221](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14221))

### 📈 Enhancements

- Implement stable semantic conventions for `code.*` attributes with opt-in support
  ([#13860](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13860))
- Add span kind configuration support for method instrumentation and declarative tooling
  ([#14014](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14014))
- Add support for vendor-specific declarative configuration properties
  ([#14016](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14016))
- Add auto-instrumentation support for AWS Secrets Manager SDK v1
  ([#14027](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14027))
- Add `aws.sns.topic.arn` semantic convention support for AWS SNS SDK v1 and v2
  ([#14035](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14035))
- Remove `thread.name` attribute from experimental JVM metrics
  ([#14061](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14061))
- Enhance and align Jetty JMX metrics with OpenTelemetry semantic conventions
  ([#14067](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14067))
- Add support for latest spring-cloud-aws versions
  ([#14207](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14207))
- Add JDBC parameter capture support for `PreparedStatement.setObject()` method
  ([#14219](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14219))
- Add `aws.lambda.resource.mapping.id` and experimental Lambda attributes for AWS Lambda SDK
  ([#14229](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14229))
- Clear context class loader from OpenTelemetry internal threads to prevent leaks
  ([#14241](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14241))

### 🛠️ Bug fixes

- Fix JDBC URL parser StringIndexOutOfBoundsException with malformed connection strings
  ([#14151](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14151))
- Fix empty units in JMX state metrics definitions
  ([#14194](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14194))

## Version 2.17.1 (2025-07-08)

### 🛠️ Bug fixes

- Backport: Fix invalid jmx state metrics empty unit
  ([#14195](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14195))

## Version 2.17.0 (2025-06-20)

### Migration notes

- Changes have been made to Tomcat metric definitions provided by JMX Metric Insight component
  - metric `http.server.tomcat.errorCount` --> `tomcat.error.count`
    - attribute: `name` --> `tomcat.request.processor.name`
    - type: Gauge --> Counter
  - metric `http.server.tomcat.requestCount` --> `tomcat.request.count`
    - attribute: `name` --> `tomcat.request.processor.name`
    - type: Gauge --> Counter
  - metric `http.server.tomcat.maxTime` --> `tomcat.request.duration.max`
    - attribute: `name` --> `tomcat.request.processor.name`
    - unit: `ms` --> `s`
  - metric `http.server.tomcat.processingTime` --> `tomcat.request.duration.sum`
    - attribute: `name` --> `tomcat.request.processor.name`
    - unit: `ms` --> `s`
  - metric `http.server.tomcat.traffic` --> `tomcat.network.io`
    - attribute: `name` --> `tomcat.request.processor.name`, `direction` --> `network.io.direction`
  - metric `http.server.tomcat.sessions.activeSessions` --> `tomcat.session.active.count`
    - attribute: `context` --> `tomcat.context`
  - metric `http.server.tomcat.threads` split into two metrics: `tomcat.thread.count` and `tomcat.thread.busy.count`
    - attribute: `name` --> `tomcat.thread.pool.name`, `state` removed

### 📈 Enhancements

- JMX metrics: require explicit unit in yaml
  ([#13796](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13796))
- Remove deprecated methods from runtime-telemetry
  ([#13885](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13885))
- ClickHouse JDBC URL support
  ([#13884](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13884))
- Support Vert.x HTTP client version 5.0
  ([#13903](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13903))
- Add metric `jvm.file_descriptor.count` to jvm runtime experimental metrics
  ([#13904](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13904))
- Add support for Vert.x SQL client version 5.0
  ([#13914](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13914))
- JMX Metric Insights - improved Tomcat metrics alignment to semconv
  and added new Tomcat metrics `tomcat.session.active.limit` and `tomcat.thread.limit`
  ([#13650](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13650))
- Apply method instrumentation only to methods
  ([#13949](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13949))
- Apply external annotation instrumentation only to methods
  ([#13948](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13948))
- Log start of spring boot starter
  ([#13882](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13882))
- Update the OpenTelemetry SDK version to 1.51.0
  ([#13992](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13992))
- Capture finatra code function name
  ([#13939](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13939))
- AWS SDK v2 Secrets Manager auto-instrumentation support
  ([#14001](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14001))
- AWS SDK v1 Step Functions auto-instrumentation support
  ([#14003](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14003))
- Add auto-instrumentation support for AWS Step Functions SDK v2
  ([#14028](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14028))
- Skip propagating context into mysql jdbc cleanup thread
  ([#14060](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14060))

### 🛠️ Bug fixes

- Fix instrumentation failure when constructor has @WithSpan annotation
  ([#13929](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13929))
- Fix structured concurrency support on jdk 25
  ([#13936](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13936))
- Fix Spring boot starter fails to load when an OpenTelemetry Bean is supplied
  ([#13972](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13972))
- Fix UCP instrumentation scope name
  ([#14029](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14029))
- Preload ThreadLocalRandom to avoid java.lang.ClassCircularityError: java/util/concurrent/ThreadLocalRandom
  ([#14030](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/14030))

## Version 2.16.0 (2025-05-15)

### ⚠️⚠️ Breaking changes ⚠️⚠️

- Remove operation name from graphql span name
  ([#13794](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13794))
- Remove deprecated property for disabling kafka metrics
  ([#13803](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13803))

### 🌟 New javaagent instrumentation

- Add Avaje Jex Instrumentation
  ([#13733](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13733))

### 📈 Enhancements

- Add Gen AI support for additional models
  ([#13682](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13682))
- Add JVM metrics to JMX instrumentation
  ([#13392](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13392))
- Add `jvm.file_descriptor.count` metric to JMX instrumentation
  ([#13722](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13722))
- Optimize lettuce argument splitter regex
  ([#13736](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13736))
- Re-enable Agent Detection on z/OS
  ([#13730](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13730))
- Add GC cause as an opt-in attribute on jvm GC related metric
  ([#13750](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13750))
- Implement stable semconv for db connection pool metrics
  ([#13785](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13785))
- Add Cloud foundry resource provider
  ([#13782](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13782))
- Add instrumentation for opensearch-rest-3.0
  ([#13823](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13823))
- Run tests with jdk24 and 25-ea
  ([#13824](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13824))
- Propagate context into CompletableFuture returned from aws2 async client methods
  ([#13810](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13810))
- Added opt-in instrumentation for transaction commit/rollback in jdbc
  ([#13709](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13709))
- Added experimental opt-in JDBC `db.query.parameter.<key>` span attributes
  ([#13719](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13719))
- Add tools support to bedrock InvokeModel instrumentation
  ([#13832](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13832))

### 🛠️ Bug fixes

- Fix instrumentation for ibm https url connection connect
  ([#13728](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13728))
- Don't wrap null ResultSet in jdbc library instrumentation
  ([#13758](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13758))
- Fix NPE in netty 3.8 instrumentation
  ([#13801](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13801))
- Fix ending server span with servlet async request
  ([#13830](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13830))

### 🧰 Tooling

- Allow advice to define custom mappings
  ([#13751](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13751))

## Version 2.15.0 (2025-04-10)

### 📈 Enhancements

- Delete deprecated java http client classes
  ([#13527](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13527))
- Support latest version of kafka client library
  ([#13544](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13544))
- Implement genai events for bedrock (streaming)
  ([#13507](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13507))
- JMX metrics support unit conversion
  ([#13448](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13448))
- Rename experimental method, use Telemetry instead of Metrics
  ([#13574](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13574))
- End metric description with dot
  ([#13559](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13559))
- Add initial gen_ai instrumentation of bedrock InvokeModel
  ([#13547](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13547))
- Delete deprecated library instrumentation methods
  ([#13575](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13575))
- Add experimental http client url.template attribute
  ([#13581](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13581))
- Add `error.type` for JDBC under `otel.semconv-stability.opt-in` flag
  ([#13331](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13331))
- Add azure resource provider
  ([#13627](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13627))
- Remove `aws.endpoint` attribute from SQS instrumentation
  ([#13620](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13620))
- Avoid conflicts with user-defined Apache Dubbo filters with default order
  ([#13625](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13625))
- Support filtering negative values from JMX metrics
  ([#13589](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13589))
- Instrument bedrock InvokeModelWithResponseStream
  ([#13607](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13607))
- Use context instead of request attributes for servlet async instrumentation
  ([#13493](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13493))
- Improve handling of quoted table names
  ([#13612](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13612))

### 🛠️ Bug fixes

- Fix aws timeseries requests misdetected as dynamodb
  ([#13579](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13579))
- Fix pekko route naming
  ([#13491](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13491))
- Fix route handling when local root span wasn't created by instrumentation api
  ([#13588](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13588))
- The `HostIdResourceProvider` should instantiate an `HostIdResource`, not an `HostResource`
  ([#13628](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13628))
- Fix OpenTelemetryPreparedStatement and the returned ResultSet.getStatement() do not match
  ([#13646](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13646))
- Fix Spring boot starter dependency resolution failure with Gradle and Java 11
  ([#13384](https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/13384))
- Fix extremely large DB statements may cause memory leak
  ([#13353](https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/13353))

## Version 2.14.0 (2025-03-13)

### Migration notes

- The `java.net.http.HttpClient` instrumentation package
  `io.opentelemetry.instrumentation.httpclient` was deprecated in favor of the new package name
  `io.opentelemetry.instrumentation.javahttpclient`
- The experimental opt-in `jvm.buffer.memory.usage` metric was renamed to
  `jvm.buffer.memory.used` in order to follow general semantic convention naming
- The Http `*TelemetryBuilder` generic signatures were simplified
  ([#12858](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12858))

### 🌟 New javaagent instrumentation

- AWS Bedrock instrumentation, following
  [Gen AI semantic conventions](https://github.com/open-telemetry/semantic-conventions/blob/v1.41.1/docs/gen-ai/README.md#semantic-conventions-for-generative-ai-systems)
  ([#13355](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13355),
  [#13408](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13408),
  [#13473](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13473),
  [#13410](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13410))
- ActiveJ HTTP server
  ([#13335](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13335))
- Spring Pulsar
  ([#13320](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13320))

### 🌟 New library instrumentation

- AWS Bedrock instrumentation, following
  [Gen AI semantic conventions](https://github.com/open-telemetry/semantic-conventions/blob/v1.41.1/docs/gen-ai/README.md#semantic-conventions-for-generative-ai-systems)
  ([#13355](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13355),
  [#13408](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13408),
  [#13473](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13473),
  [#13410](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13410))

### 📈 Enhancements

- Support virtual threads in Spring Scheduling instrumentation
  ([#13370](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13370))
- Redact query string values for http client spans
  ([#13114](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13114))
- Support attribute lowercase modifier in JMX metrics yaml definitions
  ([#13385](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13385))
- Add tapir path matching within pekko instrumentation
  ([#13386](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13386))
- Support latest Axis2 version
  ([#13490](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13490))
- Add instrumentation for Lambda Java interface HandleStreamRequest
  ([#13466](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13466))
- Remove usage of gRPC internal api
  ([#13510](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13510))
- Add options to disable gRPC per-message events
  ([#13443](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13443))
- Add @WithSpan option to break from existing context and start a new trace
  ([#13112](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13112))

### 🛠️ Bug fixes

- Fix `NoSuchElementException` thrown by Akka instrumentation
  ([#13360](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13360))
- Fix Spring Boot Starter MDC instrumentation for Logback not injecting `trace_id`
  ([#13391](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13391))
- Fix opt-in invoke dynamic instrumentation mechanism in OpenJ9
  ([#13282](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13282))
- Fix spans in Pekko instrumentation on server timeout
  ([#13435](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13435))
- Avoid overriding user's `trace_id` in Log4j MDC instrumentation
  ([#13479](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13479))
- Fix gRPC message ID attribute
  ([#13443](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13443))

## Version 2.13.3 (2025-02-28)

### 🛠️ Bug fixes

- Backport: Fix failure to start when AWS Resource Provider is enabled
  ([#13420](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13420))

## Version 2.13.2 (2025-02-27)

### 🛠️ Bug fixes

- Backport: Fix Spring boot starter dependency resolution failure with Gradle and Java 11
  ([#13402](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13402))

## Version 2.13.1 (2025-02-18)

### 🛠️ Bug fixes

- Backport: Fix double instrumentation of Java runtime metrics
  ([#13339](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13339))

## Version 2.13.0 (2025-02-17)

### Migration notes

- `io.opentelemetry.instrumentation.api.incubator.semconv.util.SpanNames` has been deprecated,
  replaced by the stable `io.opentelemetry.instrumentation.api.semconv.util.SpanNames`
- In preparation for stabilizing HTTP library instrumentation, the classes and methods
  that were deprecated in the prior two releases have now been removed
  ([#13135](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13135),
  [#13150](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13150))
- Deprecated Dubbo instrumentation method was removed
  ([#13076](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13076))

### 🌟 New javaagent instrumentation

- `jdk.httpserver` instrumentation
  ([#13243](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13243))

### 🌟 New library instrumentation

- `jdk.httpserver` instrumentation
  ([#13243](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13243))

### 📈 Enhancements

- Add database client metrics to Lettuce instrumentation
  ([#13032](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13032))
- Stabilize io.opentelemetry.instrumentation.api.semconv.util.SpanNames
  ([#12487](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12487))
- Implement ExtendedTextMapGetter in http server instrumentations
  ([#13053](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13053))
- Implement ExtendedTextMapGetter in kafka-clients instrumentation
  ([#13068](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13068))
- Scrub system property secrets from process resource attribute values
  ([#13225](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13225))
- Add database client metrics to AWS SDK 2.x DynamoDB instrumentation
  ([#13283](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13283))
- Add runtime metrics to Spring boot starter
  ([#13173](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13173))

### 🛠️ Bug fixes

- Fix akka shutdown hanging
  ([#13073](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13073))
- Fix MalformedInputException on z/OS
  ([#13042](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13042))
- Fix scope leak in aws sdk instrumentation
  ([#13129](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13129))
- Fix MapConverter does not get initialized when `OTEL_SDK_DISABLED` is set to true
  ([#13224](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13224))
- Fix logback appender on android
  ([#13234](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13234))
- Fix Ktor 3 CallLogging and StatusPages don't have Trace IDs
  ([#13239](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13239))
- Fix Micrometer-bridge breaking Spring Actuator metrics
  ([#13083](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13083))

## Version 2.12.0 (2025-01-17)

### Migration notes

- Some Java agent instrumentation suppression keys have been renamed to match their module names:
  - `elasticsearch-rest-6.0` --> `elasticsearch-rest-6.4`
  - `internal-application-logging` --> `internal-application-logger`
  - `javalin-5` -> `javalin-5.0`
  - `pulsar-2.8.0` -> `pulsar-2.8`
- In preparation for stabilizing HTTP library instrumentation soon:
  - `setCaptured*Headers(List)` methods in `*TelemetryBuilder` classes were changed to
    `setCaptured*Headers(Collection)`
    ([#12901](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12901))
  - `setKnownMethods(Set)` methods in `*TelemetryBuilder` classes were changed to
    `setKnownMethods(Collection)`
    ([#12902](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12902))

### 📈 Enhancements

- Support `ExtendedTextMapGetter` in gRPC instrumentation
  ([#13011](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13011))
- Add database client metrics in DynamoDB instrumentation
  ([#13033](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13033))
- Propagate context into async http client CompletableFuture callbacks
  ([#13041](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13041))
- Exclude spring routing data source from Spring Starter instrumentation
  ([#13054](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13054))
- Instrument jdbc batch queries
  ([#12797](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12797))

### 🛠️ Bug fixes

- Fix incorrect dubbo trace caused by using rpcContext.isProviderSide()
  ([#12930](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12930))
- Fix ClickHouse query failing with syntax error
  ([#13020](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13020))
- Fix instrumentation module not loading silently when duplicate helper classnames are detected
  ([#13005](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13005))
- Fix compatibility problem due to DubboHeadersGetter#keys in Dubbo 2.7.6 and 2.7.7
  ([#12982](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12982))
- Fix appender install for async Logback appenders
  ([#13047](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/13047))

## Version 2.11.0 (2024-12-23)

### Migration notes

In preparation for stabilizing HTTP library instrumentation soon:

- `addAttributeExtractor` methods in a few `*TelemetryBuilder` classes have been deprecated
  and renamed to `addAttributesExtractor` (which is how most of them were named already)
  ([#12860](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12860))
- `setEmitExperimental*` methods in `*TelemetryBuilder` classes have been deprecated and moved
  to internal/experimental classes, see Javadoc `@deprecated` for exact relocation
  ([#12847](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12847))
- `ApacheHttpClient5*` classes have been deprecated and renamed to `ApacheHttpClient*`
  ([#12854](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12854))
- `RatpackTelemetry*` classes have been deprecated and split into `RatpackClientTelemetry*`
  and `RatpackServerTelemetry*`
  ([#12853](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12853))
- `SpringWebfluxTelemetry*` classes have been deprecated and split into
  `SpringWebfluxClientTelemetry*` and `SpringWebfluxServerTelemetry*`
  ([#12852](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12852))
- `ArmeriaTelemetry*` classes have been deprecated and split into `ArmeriaClientTelemetry*`
  and `ArmeriaServerTelemetry*`
  ([#12851](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12851))
- `*KtorClientTracing*` and `*KtorServerTracing*` have been deprecated and renamed to
  `*KtorClientTelemetry*` and `*KtorServerTelemetry*`
  ([#12855](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12855))
- Experimental opt-in attribute `spring-webflux.handler.type` was removed in favor of
  standard `code.*` attributes
  ([#12887](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12887))

### 📈 Enhancements

- Map lettuce 5.1 `db.namespace` to `db.name` (unless using experimental database semconv stability opt-in)
  ([#12609](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12609))
- Log4j2: add option to fill code attributes
  ([#12592](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12592))
- Fill jvm.thread.state attribute for jvm.thread.count metric on jdk8
  ([#12724](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12724))
- Update Spring Scheduling `code.*` attribute extraction for latest release of Spring Scheduling
  ([#12739](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12739))
- Add jctools classes to `reflect-config.json` for better native image support
  ([#12736](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12736))
- Support Pulsar Client send message with transaction
  ([#12731](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12731))
- Implement reading of simple key-value Logstash JSON Marker attributes
  ([#12513](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12513))
- Add agent instrumentation for Ratpack 1.7+
  ([#12572](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12572))
- Added `spring-scheduling.enabled` property to spring-configuration-metadata.json
  ([#12791](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12791))
- Remove class files from spring-boot-autoconfigure source jar
  ([#12798](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12798))
- Updated Camel rules adding route.started, route.added, and thread pools' pool.core_size
  ([#12763](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12763))
- Add database client metrics (when using experimental database semconv stability opt-in)
  ([#12806](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12806),
  [#12818](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12818))
- Add dynamodb instrumenter for aws v1_11 sdk
  ([#12756](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12756))
- Remove public suffixes list from the agent
  ([#10763](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10763))
- Add an option to disable automatic kafka interceptor configuration in spring starter
  ([#12833](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12833))
- Add code attributes to spring webmvc controller spans
  ([#12839](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12839))
- Hibernate 6: don't record error on NoResultException
  ([#12879](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12879))
- Add support for missing spring list properties
  ([#12819](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12819))
- Ktor: support setting custom `spanNameExtractor` (#12842)
  ([#12850](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12850))
- Rename "db.client.connections.usage" to "db.client.connection.count"
  (when using experimental database semconv stability opt-in)
  ([#12886](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12886))
- Support Struts 7.0
  ([#12935](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12935))
- Support latest Ktor release
  ([#12937](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12937))

### 🛠️ Bug fixes

- Logback: don't make MDCPropertyMap of logging event immutable
  ([#12718](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12718))
- Avoid exception when redisson address is null
  ([#12883](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12883))
- Add close to fix CWE-404
  ([#12908](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12908))

## Version 2.10.0 (2024-11-13)

### 🌟 New javaagent instrumentation

- Ktor 3 instrumentation
  ([#12562](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12562))

### 🌟 New library instrumentation

- Ktor 3 instrumentation
  ([#12562](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12562))

### Migration notes

- Spring Boot Starter Scheduling instrumentation scope name changed from
  `io.opentelemetry.spring-scheduling-3.1` to `io.opentelemetry.spring-boot-autoconfigure`
  to reflect the module's name.
- Default flush timeout for aws lambda javaagent instrumentation changed from 1 second
  to 10 seconds to match the flush timeout used in the aws lambda library instrumentation.
  ([#12576](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12576))

### 📈 Enhancements

- Delegate loading of java package to platform loader
  ([#12505](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12505))
- Set up virtual field transforms before otel sdk is initialized
  ([#12444](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12444))
- Update azure-core-tracing-opentelemetry version and improve HTTP suppression to back off
  when Azure SDK tracing is disabled.
  ([#12489](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12489))
- Ktor2 http client uses low level instrumentation
  ([#12530](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12530))
- Add logback mdc instrumentation to spring boot starter
  ([#12515](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12515))
- Run class load listener only once
  ([#12565](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12565))
- Remove duplicate byte buddy classes to reduce agent jar file size
  ([#12571](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12571))
- Support additional JVM arg syntax in service name resource detector
  ([#12544](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12544))

### 🛠️ Bug fixes

- Fix derby directory connection string parser
  ([#12479](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12479))
- Improve whitespace handling in oracle jdbc url parser
  ([#12512](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12512))
- Fix SpanKey bridging for unbridgeable span
  ([#12511](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12511))
- Fix lettuce instrumentation and tests to pass against latest version
  ([#12552](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12552))
- Fix Kafka initialization occasionally failed due to concurrent injection of
  OpenTelemetryMetricsReporter
  ([#12583](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12583))

## Version 2.9.0 (2024-10-17)

### 📈 Enhancements

- Allow JMX Insight reuse for remote connections
  ([#12178](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12178))
- Add opentelemetry-semconv-incubating to bom-alpha
  ([#12266](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12266))
- Bridge more incubating api
  ([#12230](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12230))
- Jetty HttpClient 12: propagate context to all response listeners
  ([#12326](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12326))
- Add Pekko Scheduler context propagation
  ([#12359](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12359))
- Add Akka Scheduler context propagation
  ([#12373](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12373))
- Add instrumentation for spring-cloud-aws SqsListener annotation
  ([#12314](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12314))
- Align SpringConfigProperties with DefaultConfigProperties
  ([#12398](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12398))
- Clear context propagation virtual field
  ([#12397](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12397))
- The opt-in experimental attribute `aws.requestId` was renamed to `aws.request_id`
  (to match the semantic conventions) and it is now emitted by default.
  ([#12352](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12352))
- Ability to set Logback argument capture with a property in Spring Boot Starter
  ([#12442](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12442))
- Support experimental declarative configuration
  ([#12265](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12265))
- Spring Boot Starter: Add auto configuration for spring scheduling instrumentation
  ([#12438](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12438))
- Extract `APIGatewayProxyRequestEvent` headers for context propagation in AWS Lambda
  instrumentation
  ([#12440](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12440))
- Support JMX state metrics
  ([#12369](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12369))
- Allow method instrumentation module to trace methods in boot loader
  ([#12454](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12454))

### 🛠️ Bug fixes

- Fix gc duration metric in runtime-telemetry-java17
  ([#12256](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12256))
- Fix vert.x route containing duplicate segments when RoutingContext.next is used
  ([#12260](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12260))
- Fixes for latest mongo version
  ([#12331](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12331))
- Fix context propagation for ratpack request body stream
  ([#12330](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12330))
- Fix lambda instrumentation to forceFlush logs also
  ([#12341](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12341))
- Can't add custom AttributeExtractor to Apache HttpClient 5 library instrumentation
  ([#12394](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12394))
- Disable logback capture arguments by default
  ([#12445](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12445))
- Add support for missing list properties in spring starter
  ([#12434](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12434))

## Version 2.8.0 (2024-09-13)

### Migration notes

- The unit on the opt-in Java 17 JFR-based metrics was updated from milliseconds to seconds
  to conform with the semantic conventions.
  If you are using the Java agent, this only affects you if you are opting in via
  `otel.instrumentation.runtime-telemetry-java17.enable-all=true`.
  ([#12084](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12084),
  [#12244](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12244))

### 📈 Enhancements

- Update Pulsar instrumentation to work with next Pulsar release
  ([#11648](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11648))
- Capture `network.peer.address` in OkHttp 3.0 instrumentation
  ([#12012](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12012))
- Add support for CXF 4.0 JAX-WS
  ([#12077](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12077))
- Add rules for capturing Apache Camel metrics exposed by JMX MBeans
  ([#11901](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11901))
- Make RocketMQ span status extractor delegate to the default extractor
  ([#12183](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12183))
- Bridge log body any value
  ([#12204](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12204))
- Add declarative config support for resource providers
  ([#12144](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12144))

### 🛠️ Bug fixes

- Fix Javaagent doesn't work with `java.net.spi.InetAddressResolverProvider`
  ([#11987](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11987))
- Fix Oracle UCP 11 metrics not emitted
  ([#12052](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12052))
- Fix wrong database info captured while using Apache ShardingSphere
  ([#12066](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12066))
- Fix RabbitMQ NullPointerException
  ([#12109](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12109))
- Fix possible `NullPointerException` in Play instrumentation
  ([#12121](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12121))
- Fix error span status for successful requests in Ktor
  ([#12161](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12161))
- Make OpenTelemetryHandlerMappingFilter handle exceptions from
  `ServletRequestPathUtils.parseAndCache()`
  ([#12221](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12221))
- Fix tracing CoroutineCrudRepository.findById
  ([#12131](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12131))
- Fix capturing context in log4j library instrumentation with async logger
  ([#12176](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12176))

## Version 1.33.6 (2024-08-26)

### 📈 Enhancements

- Backport: Update the OpenTelemetry SDK version to 1.41.0
  ([#12071](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12071))

## Version 2.7.0 (2024-08-16)

### 📈 Enhancements

- Add span baggage processor
  ([#11697](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11697))
- Improve tomcat version detection
  ([#11936](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11936))
- Improve akka route handling with java dsl
  ([#11926](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11926))
- Ignore Alibaba fastjson ASMClassLoader
  ([#11954](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11954))
- Use `aws-lambda-java-serialization` library, which is available by default, while deserializing
  input and serializing output
  ([#11868](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11868))
- Logback appender: map timestamp in nanoseconds if possible
  ([#11974](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11974))
- Save ILoggingEvent.getArgumentArray() arguments from Logback
  ([#11865](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11865))
- Update Java 17-based metrics to stable semconv
  ([#11914](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11914))
- Add Pulsar Consumer metrics
  ([#11891](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11891))

### 🛠️ Bug fixes

- Fix missing throw statement in RestClientWrapper
  ([#11893](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11893))
- Fix ClickHouse tracing when database name not included in connection string
  ([#11852](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11852))
- Fix class cast exception, noop meter does not implement incubating API
  ([#11934](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11934))
- Closing a kafka producer/consumer should not disable metrics from other consumers/producers
  ([#11975](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11975))
- Fix ending span in Ktor plugin
  ([#11726](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11726))
- Fix netty memory leak
  ([#12003](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/12003))

## Version 1.33.5 (2024-07-25)

### 📈 Enhancements

- Backport: Update the OpenTelemetry SDK version to 1.40.0
  ([#11879](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11879))

## Version 2.6.0 (2024-07-17)

The Spring Boot Starter (`opentelemetry-spring-boot-starter`) is now stable.

### Migration notes

- The `opentelemetry-spring-boot` and `opentelemetry-spring-boot-3` artifacts have been merged
  into a single artifact named `opentelemetry-spring-boot-autoconfigure`
  which supports both Spring Boot 2 and Spring Boot 3
- Two experimental HTTP metrics have been renamed:
  - `http.server.request.size` &rarr; `http.server.request.body.size`,
  - `http.server.response.size` &rarr; `http.server.response.body.size`

### 🌟 New javaagent instrumentation

- Javalin
  ([#11587](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11587))
- ClickHouse
  ([#11660](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11660))

### 📈 Enhancements

- Support HTTP client instrumentation configuration in Spring starter
  ([#11620](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11620))
- Influxdb client: don't fill `db.statement` for create/drop database and write operations
  ([#11557](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11557))
- Support `otel.instrumentation.common.default-enabled` in the Spring starter
  ([#11746](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11746))
- Support Jetty HTTP client 12
  ([#11519](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11519))
- Add Pulsar `messaging.producer.duration` metric
  ([#11591](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11591))
- Improve instrumentation suppression behavior
  ([#11640](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11640))
- Propagate OpenTelemetry context through custom AWS client context for Lambda direct calls
  ([#11675](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11675))
- Spring Native support for `@WithSpan`
  ([#11757](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11757))
- Support HTTP server instrumentation config properties in the Spring starter
  ([#11667](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11667))

### 🛠️ Bug fixes

- Fix `http.server.active_requests` metric with async requests
  ([#11638](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11638))

## Version 1.33.4 (2024-06-19)

### 📈 Enhancements

- Backport: Undertow, run response customizer on all ServerConnection implementations
  ([#11548](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11548))
- Backport: Improve security manager support
  ([#11606](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11606))
- Backport: Update the OpenTelemetry SDK version to 1.39.0
  ([#11603](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11603))

### 🛠️ Bug fixes

- Backport: Avoid NullPointerException when JMS destination is not available
  ([#11577](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11577))
- Backport: Fix Spring Kafka instrumentation closing the trace too early
  ([#11592](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11592))
- Backport: Fix gRPC instrumentation adding duplicates to metadata instead of overwriting
  ([#11604](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11604))
- Backport: Fix request header capture corrupting tomcat request
  ([#11607](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11607))

## Version 2.5.0 (2024-06-17)

### 📈 Enhancements

- Add support for Informix connection string parsing in JDBC instrumentation
  ([#11542](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11542))
- Generate an SBOM for the javaagent artifact
  ([#11075](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11075))
- Extract sql operation even when the sanitizer is disabled
  ([#11472](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11472))
- Improve security manager support
  ([#11466](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11466))
- Generate Log4j2Plugin.dat for OpenTelemetryAppender
  ([#11503](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11503))
- Stop kotlin coroutine dispatcher from propagating context
  ([#11500](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11500))
- Handle Vert.x sub routes
  ([#11535](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11535))
- Undertow: run response customizer on all ServerConnection implementations
  ([#11539](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11539))
- Allow configuring MDC key names for trace_id, span_id, trace_flags
  ([#11329](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11329))
- Apply async end strategy to all kotlin coroutine flows
  ([#11583](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11583))

### 🛠️ Bug fixes

- Fix container.id issue in some crio scenarios
  ([#11382](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11382))
- Fix Finagle http client context propagation
  ([#11400](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11400))
- Fix sporadically failing finagle test
  ([#11441](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11441))
- Fix request header capture corrupting tomcat request
  ([#11469](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11469))
- Fix Ktor server instrumentation when Ktor client library is not present
  ([#11454](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11454))
- Fix gRPC instrumentation adding duplicates to metadata instead of overwriting
  ([#11308](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11308))
- Avoid NullPointerException when JMS destination is not available
  ([#11570](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11570))
- Fix Spring Kafka instrumentation closing the trace too early
  ([#11471](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11471))

## Version 1.33.3 (2024-05-21)

### 📈 Enhancements

- Backport: Fix the logic to get container.id resource attribute
  ([#11333](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11333))
- Backport: Update the OpenTelemetry SDK version to 1.38.0
  ([#11386](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11386))
- Backport: Fix a bug in undertow instrumentation related to HTTP/2
  ([#11387](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11387))
- Backport: Fix container.id issue in some crio scenarios
  ([#11405](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11405))

## Version 2.4.0 (2024-05-18)

### 🌟 New javaagent instrumentation

- InfluxDB
  ([#10850](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10850))
- Armeria gRPC
  ([#11351](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11351))
- Apache ShenYu
  ([#11260](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11260))

### 📈 Enhancements

- Instrument ConnectionSource in Akka/Pekko HTTP Servers
  ([#11103](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11103))
- Use constant span name when using Spring AMQP AnonymousQueues
  ([#11141](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11141))
- Add support for `RestClient` in Spring starter
  ([#11038](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11038))
- Add support for WebFlux server in Spring starter
  ([#11185](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11185))
- Add async operation end strategy for Kotlin coroutines flow
  ([#11168](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11168))
- Add automatic JDBC instrumentation to the Spring starter
  ([#11258](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11258))
- Add `StructuredTaskScope` instrumentation
  ([#11202](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11202))
- Allow reading OTel context from reactor ContextView
  ([#11235](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11235))
- Add spring starter r2dbc support
  ([#11221](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11221))
- Enable instrumentation of Spring EJB clients
  ([#11104](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11104))
- Support `otel.instrumentation.kafka.experimental-span-attributes` in Spring starter
  ([#11263](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11263))
- Remove incubating semconv dependency from library instrumentation
  ([#11324](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11324))
- Add extension functions for Ktor plugins
  ([#10963](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10963))
- Add dedicated flag for R2DBC statement sanitizer
  ([#11384](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11384))
- Allow library instrumentations to override span name
  ([#11355](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11355))
- Don't sanitize PostgreSQL parameter markers
  ([#11388](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11388))
- Make statement sanitizer configurable for Spring Boot
  ([#11350](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11350))

### 🛠️ Bug fixes

- Fix GraphQL instrumentation to work with latest version
  ([#11142](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11142))
- Fix jmx-metrics on WildFly
  ([#11151](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11151))
- End gRPC server span in onComplete instead of close
  ([#11170](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11170))
- Fix a bug in undertow instrumentation related to HTTP/2
  ([#11361](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11361))
- Armeria http client reports wrong protocol version
  ([#11334](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11334))
- Use daemon thread for scheduling in jmx-metrics BeanFinder
  ([#11337](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11337))

## Version 1.33.2 (2024-04-20)

### 📈 Enhancements

- Backport: elasticsearch-java 7.17.20 has native instrumentation
  ([#11098](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11098))
- Update the OpenTelemetry SDK version to 1.37.0
  ([#11118](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11118))
- Backport: graphql-java-22.0 support
  ([#11171](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11171))

## Version 2.3.0 (2024-04-12)

### 📈 Enhancements

- Handle async requests in spring mvc library instrumentation
  ([#10868](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10868))
- Support statement sanitizer enabled flag in lettuce 5.1 instrumentation
  ([#10922](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10922))
- Remove AWS Active Tracing span linking
  ([#10930](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10930))
- Make spring boot honor the standard environment variables for maps
  ([#11000](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11000))
- Pulsar: use span links when receive telemetry is enabled
  ([#10650](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10650))
- Rename `messaging.kafka.destination.partition` to `messaging.destination.partition.id`
  ([#11086](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11086))
- Support `service.instance.id` in spring starter
  ([#11071](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11071))
- Add library instrumentation for RestTemplateBuilder
  ([#11054](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11054))
- Add cloud resource providers in spring starter
  ([#11014](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11014))

### 🛠️ Bug fixes

- Fix disabling virtual thread context propagation
  ([#10881](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10881))
- Fix virtual thread instrumentation for jdk 21 ea versions
  ([#10887](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10887))
- Fix spring kafka interceptor wrappers not delegating some methods
  ([#10935](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10935))
- AWS Lambda Runtime legacy internal handlers need to be ignored from being instrumented and so
  traced …
  ([#10942](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10942))
- Metro: ignore UnsupportedOperationException when updating span name
  ([#10996](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10996))
- Fix jedis plugin for 2.7.2
  ([#10982](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10982))
- Fix idle in druid instrumentation
  ([#11079](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/11079))

## Version 1.33.1 (2024-03-20)

### 📈 Enhancements

- Backport: Capture `http.route` for akka-http
  ([#10777](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10777))
- Update the OpenTelemetry SDK version to 1.36.0
  ([#10866](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10866))

## Version 2.2.0 (2024-03-14)

### Migration notes

- Remove deprecated spring properties
  ([#10454](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10454))

### 🌟 New javaagent instrumentation

- Add cloud resource detectors in javaagent, but keep them disabled by default
  ([#10754](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10754))
- Add support for XXL-JOB
  ([#10421](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10421))

### 📈 Enhancements

- Don't fill network peer for cassandra SniEndPoint
  ([#10573](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10573))
- Spring boot starter: add service.version detection, improve service.name detection
  ([#10457](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10457))
- Always create a JMS consumer span
  ([#10604](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10604))
- Ability to disable the automatic Logback appender addition
  ([#10629](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10629))
- Allow excluding all methods of a class
  ([#10753](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10753))
- Preserve attribute type for logback key value pairs
  ([#10781](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10781))
- Add instrumentation for graphql 20 that does not use deprecated methods
  ([#10779](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10779))
- Capture http.route for pekko-http
  ([#10799](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10799))
- Normalize SQL IN(?, ?, ...) statements to "in(?)" to reduce cardinality of db.statement attribute
  ([#10564](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10564))
- Capture `db.operation` for CREATE/DROP/ALTER SQL statement
  ([#10020](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10020))
- Ignore AWS Lambda Runtime internal handlers
  ([#10736](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10736))
- Spring use SDK autoconfig
  ([#10453](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10453))
- Add manifest resource detector
  ([#10621](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10621))
- Add instrumentation for jetty 12
  ([#10575](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10575))
- add host.id resource provider
  ([#10627](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10627))
- Spring starter includes annotation dependency
  ([#10613](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10613))

### 🛠️ Bug fixes

- Don't fail spring application startup if sdk is disabled
  ([#10602](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10602))
- Fix shading aws propagator
  ([#10669](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10669))
- Disable http and rpc metrics when advice can not be applied
  ([#10671](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10671))
- Fix native tests
  ([#10685](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10685))
- Fix tomcat instrumentation when user includes wrong servlet api
  ([#10757](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10757))
- Override xray trace header instead of appending
  ([#10766](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10766))
- Fix spring boot starter failing without logback
  ([#10802](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10802))
- Fix spring kafka context leak when batch listener is retried
  ([#10741](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10741))
- Fix the logic to get container.id resource attribute
  ([#10737](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10737))
- Configure kafka metrics reporter as class
  ([#10855](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10855))
- Disable context propagation when virtual thread is switched to the carrier thread
  ([#10854](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10854))

## Version 1.33.0 (2024-02-28)

### Migration notes

- The deprecated Jaeger exporter has been removed
  ([#10524](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10524))

### 📈 Enhancements

- Backport: Set route only on the SERVER span
  ([#10580](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10580))
- Update the OpenTelemetry SDK version to 1.35.0
  ([#10524](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10524))

## Version 2.1.0 (2024-02-16)

### Migration notes

- Deprecated config properties have been removed in favor of the new names:
  - `otel.instrumentation.kafka.client-propagation.enabled` ->
    `otel.instrumentation.kafka.producer-propagation.enabled`
  - `otel.instrumentation.netty.always-create-connect-span` ->
    `otel.instrumentation.netty.connection-telemetry.enabled`
  - `otel.instrumentation.http.capture-headers.client.request` ->
    `otel.instrumentation.http.client.capture-request-headers`
  - `otel.instrumentation.http.capture-headers.client.response` ->
    `otel.instrumentation.http.client.capture-response-headers`
  - `otel.instrumentation.http.capture-headers.server.request` ->
    `otel.instrumentation.http.server.capture-request-headers`
  - `otel.instrumentation.http.capture-headers.server.response` ->
    `otel.instrumentation.http.server.capture-response-headers`
  - `otel.instrumentation.http.client.emit-experimental-metrics` ->
    `otel.instrumentation.http.client.emit-experimental-telemetry`
  - `otel.instrumentation.http.server.emit-experimental-metrics` ->
    `otel.instrumentation.http.server.emit-experimental-telemetry`
    ([#10349](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10349))
- The deprecated Jaeger exporter has been removed
  ([#10241](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10241))
- Actuator instrumentation has been disabled by default.
  You can enable using `OTEL_INSTRUMENTATION_SPRING_BOOT_ACTUATOR_AUTOCONFIGURE_ENABLED=true`
  or `-Dotel.instrumentation.spring-boot-actuator-autoconfigure.enabled=true`.
  ([#10394](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10394))
- Spring starter: removed support for the deprecated
  @io.opentelemetry.extension.annotations.WithSpan
  annotation. Use @io.opentelemetry.instrumentation.annotations.WithSpan annotation instead.
  ([#10530](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10530))

### 🌟 New javaagent instrumentation

- MyBatis framework instrumentation
  ([#10258](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10258))
- Finagle instrumentation
  ([#10141](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10141))

### 🌟 New library instrumentation

- Apache HttpClient 5 instrumentation
  ([#10100](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10100))

### 📈 Enhancements

- Spring starter: add distro version resource attribute
  ([#10276](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10276))
- Add context propagation for rector schedulers
  ([#10311](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10311))
- Spring starter: automatic addition of the OTel Logback appender
  ([#10306](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10306))
- Spring starter: add resource detectors
  ([#10277](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10277))
- Allow closing the observables for System and Process metrics gathered by OSHI
  ([#10364](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10364))
- Spring starter: Allow to configure the OTel Logback appender from system properties
  ([#10355](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10355))
- Spring starter: re-use sdk logic for configuring otlp exporters
  ([#10292](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10292))
  - All available spring starter properties (including the new properties) can be found
    [here](https://github.com/open-telemetry/opentelemetry-java-instrumentation/blob/v2.1.0/instrumentation/spring/spring-boot-autoconfigure/src/main/resources/META-INF/additional-spring-configuration-metadata.json)
  - You can also use auto-completion in your IDE to see the available properties in
    `application.properties` or `application.yml`
- Spring starter: add SystemOutLogRecordExporter
  ([#10420](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10420))
- Spring starter: use duration parser of config properties
  ([#10512](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10512))
- Spring starter: support `otel.propagators`
  ([#10408](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10408))
- Set route only on the SERVER span
  ([#10290](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10290))
- Convert Apache HttpClient 4.3 library instrumentation to "low-level" HTTP instrumentation
  ([#10253](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10253))

### 🛠️ Bug fixes

- Fix log replay of the Log4j 2 appender
  ([#10243](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10243))
- Fix Netty addListener instrumentation
  ([#10254](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10254))
- Fix Calling shutdown() multiple times warning in spring starter
  ([#10222](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10222))
- Correctly fix NPE in servlet AsyncListener
  ([#10250](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10250))
- add @ConditionalOnMissingBean to LoggingMetricExporter
  ([#10283](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10283))
- Make Netty Instrumentation HttpServerRequestTracingHandler propagate "Channel Inactive" event
  to downstream according to parent contract
  ([#10303](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10303))
- Improve rediscala instrumentation to address sporadic test failure
  ([#10301](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10301))
- Undertow: restore attached context only when it is for different trace
  ([#10336](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10336))
- Reactor kafka wrapper delegates to wrong method
  ([#10333](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10333))
- Spring starter: add missing LoggingMetricExporterAutoConfiguration to spring factories
  ([#10282](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10282))
- Spring starter: Fix MapConverter does not get initialized if some exporters are turned off
  ([#10346](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10346))
- Update azure-core-tracing-opentelemetry version and fix double-collection for synchronous
  HTTP requests
  ([#10350](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10350))
- Allow OSGI dynamic import for `io.opentelemetry` package when matching
  ([#10385](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10385))
- Use direct peer address in `client.address` when X-Forwarded-For is not present
  ([#10370](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10370))
- Netty: don't expose tracing handler in handlers map
  ([#10410](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10410))
- Wrap request to avoid modifying attributes of the original request
  ([#10389](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10389))
- Fix JarAnalyzer warnings on Payara
  ([#10458](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10458))
- Return wrapped connection from `Statement.getConnection()`
  ([#10554](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10554))
- Spring starter: Fix `otel.propagators`
  ([#10559](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10559))
- Populate `server.address` and `server.port` in Cassandra instrumentation
  ([#10357](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10357))

### 🧰 Tooling

- Allow multiple invokedynamic InstrumentationModules to share classloaders
  ([#10015](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10015))

## Version 1.32.1 (2024-02-02)

### 📈 Enhancements

- Backport: update jackson packages to v2.16.1
  ([#10198](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10198),
  [#10199](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10199))
- Backport: implement forEach support for aws sqs tracing list
  ([#10195](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10195))
- Backport: Bridge metric advice in OpenTelemetry API 1.32
  ([#10026](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10026))
- Update the OpenTelemetry SDK version to 1.34.1
  ([#10320](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10320))

### 🛠️ Bug fixes

- Backport: Handle authority from request when HttpHost is null
  ([#10204](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10204))
- Backport: Null check for nullable response object in aws sdk 1.1 instrumentation
  ([#10029](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10029))
- Backport: Make Netty Instrumentation HttpServerRequestTracingHandler propagate "Channel Inactive"
  event to downstream according to parent contract
  ([#10303](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10303))
- Backport: Fix Netty addListener instrumentation
  ([#10254](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10254))
- Backport: Update azure-core-tracing-opentelemetry version and fix sync suppression
  ([#10350](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10350))

## Version 2.0.0 (2024-01-12)

The 2.0.0 release contains significant breaking changes that will most likely affect all users,
please be sure to read the breaking changes below carefully.

Note: 1.32.x will be security patched for at least 6 months in case some of the changes below are
too disruptive to adopt right away.

### ⚠️⚠️ Breaking changes ⚠️⚠️

- The default OTLP protocol has been changed from `grpc` to `http/protobuf` in order to align with
  the [specification](https://github.com/open-telemetry/opentelemetry-specification/blob/v1.28.0/specification/protocol/exporter.md#specify-protocol).
  You can switch to the `grpc` protocol using `OTEL_EXPORTER_OTLP_PROTOCOL=grpc`
  or `-Dotel.exporter.otlp.protocol=grpc`.
- Micrometer metric bridge has been disabled by default. You can enable it using
  `OTEL_INSTRUMENTATION_MICROMETER_ENABLED=true`
  or `-Dotel.instrumentation.micrometer.enabled=true`.
- The OTLP logs exporter is now enabled by default. You can disable it using
  `OTEL_LOGS_EXPORTER=none` or `-Dotel.logs.exporter=none`.
- Controller spans are now disabled by default. You can enable them using
  `OTEL_INSTRUMENTATION_COMMON_EXPERIMENTAL_CONTROLLER_TELEMETRY_ENABLED=true`
  or `-Dotel.instrumentation.common.experimental.controller-telemetry.enabled=true`.
- View spans are now disabled by default. You can enable them using
  `OTEL_INSTRUMENTATION_COMMON_EXPERIMENTAL_VIEW_TELEMETRY_ENABLED=true`
  or `-Dotel.instrumentation.common.experimental.view-telemetry.enabled=true`.
- ⚠️⚠️ Stable HTTP semantic conventions are now emitted ⚠️⚠️
  - TOO MANY CHANGES TO LIST HERE, be sure to review the full
    [list of changes](https://github.com/open-telemetry/semantic-conventions/blob/main/docs/non-normative/http-migration.md#summary-of-changes).
- Stable JVM semantic conventions are now emitted.
  - Memory metrics
    - `process.runtime.jvm.memory.usage` renamed to `jvm.memory.used`
    - `process.runtime.jvm.memory.committed` renamed to `jvm.memory.committed`
    - `process.runtime.jvm.memory.limit` renamed to `jvm.memory.limit`
    - `process.runtime.jvm.memory.usage_after_last_gc` renamed to `jvm.memory.used_after_last_gc`
    - `process.runtime.jvm.memory.init` renamed to `jvm.memory.init` (still experimental)
    - Metric attributes
      - `type` renamed to `jvm.memory.type`
      - `pool` renamed to `jvm.memory.pool.name`
  - Garbage collection metrics
    - `process.runtime.jvm.gc.duration` renamed to `jvm.gc.duration`
    - Metric attributes
      - `name` renamed to `jvm.gc.name`
      - `action` renamed to `jvm.gc.action`
  - Thread metrics
    - `process.runtime.jvm.threads.count` renamed to `jvm.threads.count`
    - Metric attributes
      - `daemon` renamed to `jvm.thread.daemon`
  - Classes metrics
    - `process.runtime.jvm.classes.loaded` renamed to `jvm.classes.loaded`
    - `process.runtime.jvm.classes.unloaded` renamed to `jvm.classes.unloaded`
    - `process.runtime.jvm.classes.current_loaded` renamed to `jvm.classes.count`
  - CPU metrics
    - `process.runtime.jvm.cpu.utilization` renamed to `jvm.cpu.recent_utilization`
    - `process.runtime.jvm.system.cpu.load_1m` renamed to `jvm.system.cpu.load_1m` (still
      experimental)
    - `process.runtime.jvm.system.cpu.utilization` renamed to `jvm.system.cpu.utilization` (still
      experimental)
  - Buffer metrics
    - `process.runtime.jvm.buffer.limit` renamed to `jvm.buffer.memory.limit` (still experimental)
    - `process.runtime.jvm.buffer.count` renamed to `jvm.buffer.count` (still experimental)
    - `process.runtime.jvm.buffer.usage` renamed to `jvm.buffer.memory.usage` (still experimental)
    - Metric attributes
      - `pool` renamed to `jvm.buffer.pool.name`

### More migration notes

- Lettuce CONNECT spans are now disabled by default. You can enable them using
  `OTEL_INSTRUMENTATION_LETTUCE_CONNECTION_TELEMETRY_ENABLED=true`
  or `-Dotel.instrumentation.lettuce.connection-telemetry.enabled=true`.
- The configuration property
  `otel.instrumentation.log4j-appender.experimental.capture-context-data-attributes` has been
  renamed to `otel.instrumentation.log4j-appender.experimental.capture-mdc-attributes`.
- MDC attribute prefixes (`log4j.mdc.` and `logback.mdc.*`) have been removed.
- The artifact `instrumentation-api-semconv` has been renamed to `instrumentation-api-incubator`.
- HTTP classes have been moved from `instrumentation-api-incubator` to `instrumentation-api`
  and as a result are now stable.

### 🌟 New javaagent instrumentation

- Vert.x redis client
  ([#9838](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9838))

### 📈 Enhancements

- Reduce reactor stack trace depth
  ([#9923](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9923))
- Implement `error.type` in `spring-webflux` and `reactor-netty` instrumentations
  ([#9967](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9967))
- Bridge metric advice in OpenTelemetry API 1.32
  ([#10026](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10026))
- Capture http.route for akka-http
  ([#10039](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10039))
- Rename `telemetry.auto.version` to `telemetry.distro.version` and add `telemetry.distro.name`
  ([#9065](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9065))
- Implement forEach support for aws sqs tracing list
  ([#10062](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10062))
- Add http client response attributes to aws sqs process spans
  ([#10074](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10074))
- Add support for `OTEL_RESOURCE_ATTRIBUTES`, `OTEL_SERVICE_NAME`, `OTEL_EXPORTER_OTLP_HEADERS`,
  and `OTEL_EXPORTER_OTLP_PROTOCOL` for spring boot starter
  ([#9950](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9950))
- Add elasticsearch-api-client as instrumentation name to elasticsearch-api-client-7.16
  ([#10102](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10102))
- Add instrumentation for druid connection pool
  ([#9935](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9935))
- Remove deprecated rocketmq setting
  ([#10125](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10125))
- JMX metrics for Tomcat with 'Tomcat' JMX domain
  ([#10115](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10115))
- Capture the SNS topic ARN under the 'messaging.destination.name' span attribute.
  ([#10096](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10096))
- Add network attributes to rabbitmq process spans
  ([#10210](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10210))
- Add UserExcludedClassloadersConfigurer
  ([#10134](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10134))
- Apply both server attributes & network attributes to Lettuce 5.1
  ([#10197](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10197))

### 🛠️ Bug fixes

- Fix aws propagator presence check in spring boot starter
  ([#9924](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9924))
- Capture authority from apache httpclient request when HttpHost is null
  ([#9990](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9990))
- Fix NoSuchBeanDefinitionException with the JDBC driver configuration in spring boot starter
  ([#9978](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9978))
- Null check for nullable response object in aws sdk 1.1 instrumentation
  ([#10029](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10029))
- Fix using opentelemetry-spring-boot with Java 8 and Gradle
  ([#10066](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10066))
- Fix transforming Java record types
  ([#10052](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10052))
- Fix warnings from the spring boot starter
  ([#10086](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10086))
- Resolve `ParameterNameDiscoverer` Bean Conflict in `spring-boot-autoconfigure`
  ([#10105](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/10105))

## Version 1.32.0 (2023-11-18)

### Migration notes

- Old server/client socket getter methods deprecated
  ([#9716](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9716))

### 📈 Enhancements

- Allow enabling receive telemetry in kafka library instrumentation
  ([#9693](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9693))
- Add JdbcTelemetry and JdbcTelemetryBuilder
  ([#9685](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9685))
- Rename http.resend_count to http.request.resend_count
  ([#9700](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9700))
- Define `url.scheme` in terms of logical operation in HTTP server semconv
  (when opting in to new semconv)
  ([#9698](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9698))
- Generate only consumer span for sqs receive message
  ([#9652](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9652))
- Replace `(client|server).socket.(address|port)` attributes with
  `network.(peer|local).(address|port)`
  (when opting in to new semconv)
  ([#9676](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9676))
- Add capability for invokedynamic InstrumentationModules to inject proxies
  ([#9565](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9565))
- Make `network.transport` and `network.type` opt-in (when opting in to new semconv)
  ([#9719](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9719))
- Factor in `X-Forwarded-Host`/`Forwarded` when capturing `server.address` and `server.port`
  (when opting in to new semconv)
  ([#9721](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9721))
- Move class that should've been internal to internal package
  ([#9725](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9725))
- Only set `server.port` when `server.address` is set (when opting in to new semconv)
  ([#9737](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9737))
- Add messaging conventions to sqs spans
  ([#9712](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9712))
- Make the JDBC driver config work with the OTel starter
  ([#9625](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9625))
- Don't normalize the '-' character in HTTP header names when opting in to new semconv
  ([#9735](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9735))
- Add instrumentation for jaxws metro 3.0+
  ([#9705](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9705))
- Change `user_agent.original` from recommended to opt-in on HTTP client spans
  ([#9776](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9776))
- Change the precedence between `:authority` and `Host` headers
  ([#9774](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9774))
- Move capturing enduser.id attribute behind a flag
  ([#9751](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9751),
  [#9788](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9788))
- Remove conditional requirement on `network.peer.address` and `network.peer.port`
  (when opting in to new semconv)
  ([#9775](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9775))
- Change `client.port` from recommended to opt-in on HTTP server spans
  (when opting in to new semconv)
  ([#9786](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9786))
- Make `url.scheme` opt in for HTTP client metrics and make `server.port` required
  (when opting in to new semconv)
  ([#9784](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9784))
- Change `http.request.body.size` and `http.response.body.size` attributes from recommended to
  opt-in
  (when opting in to new semconv)
  ([#9799](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9799))
- Capture `http.route` in spring-cloud-gateway
  ([#9597](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9597))
- Always set messaging operation
  ([#9791](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9791))
- Change `network.protocol.name` from opt-in to conditionally required
  (when opting in to new semconv)
  ([#9797](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9797))
- Support specifying `spring.application.name` in the `bootstrap.properties`, `bootstrap.yml`
  and `bootstrap.yaml`
  ([#9801](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9801))
- Add process spans to aws-1 sqs instrumentation
  ([#9796](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9796))
- Implement capturing message headers for aws1 sqs spans
  ([#9824](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9824))
- Add process spans to aws2 sqs instrumentation
  ([#9778](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9778))
- Add `service.name` to MDC
  ([#9647](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9647))
- Capture enduser attributes in Spring Security
  ([#9777](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9777))
- Capture message id in aws1 sqs instrumentation
  ([#9841](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9841))
- Implement capturing message headers for aws2 sqs spans
  ([#9842](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9842))
- Move kafka metrics to separate instrumentation module
  ([#9862](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9862))
- Capture logback logger context properties
  ([#9553](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9553))
- Stable JVM semconv implementation: classes
  ([#9821](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9821))
- Stable JVM semconv implementation: threads
  ([#9839](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9839))
- Stable JVM semconv implementation: GC
  ([#9890](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9890))
- Bridge incubator metrics apis
  ([#9884](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9884))
- Ability to instrument logs before OTel injection into OTel appenders
  ([#9798](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9798))
- Suppress instrumentation based on suppress Context key
  ([#9739](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9739))
- Stable JVM semconv implementation: the rest
  ([#9896](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9896))

### 🛠️ Bug fixes

- Fix armeria server instrumentation for http2
  ([#9723](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9723))
- Guard against null list from aws SQS lib
  ([#9710](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9710))
- Fix parsing port from mariadb jdbc url
  ([#9863](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9863))

### 🧰 Tooling

- Improve disableShadowRelocate
  ([#9715](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9715))
- Allow injection of helper bytecode as resources
  ([#9752](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9752))
- Rewrite @Advice.Enter for indy advice
  ([#9887](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9887))

## Version 1.31.0 (2023-10-12)

### 🌟 New javaagent instrumentation

- Apache Pekko
  ([#9527](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9527))

### 📈 Enhancements

- Add instrumentation for vert.x sql client withTransaction method
  ([#9462](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9462))
- Improve hibernate reactive instrumentation
  ([#9486](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9486))
- Support application.yaml files in SpringBootServiceNameDetector
  ([#9515](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9515))
- Add Spring Boot service version finder / ResourceProvider
  ([#9480](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9480))
- Split hibernate reactive instrumentation
  ([#9531](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9531))
- Rework reactor netty context tracking
  ([#9286](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9286))
- Improve spring data reactive instrumentation
  ([#9561](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9561))
- Support akka http latest version
  ([#9573](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9573))
- Enhance AWS SDK Instrumentation with Detailed HTTP Error Information
  ([#9448](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9448))
- Update HTTP metrics' descriptions
  ([#9635](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9635))
- Remove server.socket.address from HTTP/RPC metrics
  ([#9633](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9633))
- Remove 0 bucket from stable HTTP metrics
  ([#9631](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9631))
- Suppress nested http client spans in aws2 instrumentation
  ([#9634](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9634))
- Implement spec changes for grpc server span error status
  ([#9641](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9641))
- Improve vertx-sql client context propagation
  ([#9640](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9640))
- Add url.scheme to HTTP client metrics
  ([#9642](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9642))
- Add support for newVirtualThreadPerTaskExecutor
  ([#9616](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9616))
- Implement error.type attribute in HTTP semconv
  ([#9466](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9466))
- Emit package events
  ([#9301](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9301))
- Added Automatic-Module-Name header to MANIFEST.MF in instrumentation libraries
  ([#9140](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9140))
- Support paths in `peer.service` mappings
  ([#9061](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9061))
- Compile ktor library instrumentation for earlier kotlin version
  ([#9661](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9661))

### 🛠️ Bug fixes

- Fix NPE happening when .headersWhen() is used (reactor-netty)
  ([#9511](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9511))
- Spring webflux: add user spans as children of the controller span
  ([#9572](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9572))
- Make netty ChannelPipeline removeLast return user handler
  ([#9584](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9584))

## Version 1.30.0 (2023-09-14)

### Migration notes

- Experimental HTTP server metrics have been split out from `HttpServerMetrics` into a separate
  class `HttpServerExperimentalMetrics`
  ([#9259](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9259))
- `HttpClientResend` has been renamed to `HttpClientResendCount`, `HttpRouteHolder`
  has been renamed to `HttpServerRoute`
  ([#9280](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9280))
- The previously deprecated `otel.javaagent.experimental.extensions` configuration was removed
  (it is replaced by `otel.javaagent.extensions`)
  ([#9378](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9378))

### 🌟 New javaagent instrumentation

- Add instrumentation for hibernate reactive
  ([#9304](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9304))

### 📈 Enhancements

- Don't log stack trace for expected exceptions in AWS SDK instrumentation
  ([#9279](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9279))
- Add support for the AWS Secrets Manager JDBC URLs
  ([#9335](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9335))
- More support for upcoming semantic convention changes
  ([#9346](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9346)
  [#9345](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9345),
  [#9320](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9320),
  [#9355](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9355),
  [#9381](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9381),
  [#9441](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9441))
- Unwrap Runnable in ThreadPoolExecutor before/after methods
  ([#9326](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9326))
- Add javaagent to instrumentation bom
  ([#9026](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9026))
- Add support for multiple headers in AlternateUrlSchemeProvider
  ([#9389](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9389))
- Skip PreparedStatement wrappers
  ([#9399](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9399))
- Disable Elasticsearch instrumentation for ES clients 8.10+
  ([#9337](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9337))
- Disable elasticsearch-rest-7.0 instrumentation when elasticsearch-java 8.10+ is present
  ([#9450](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9450))
- Use attributes advice for HTTP & RPC metrics
  ([#9440](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9440))
- Update Messaging semantic conventions to 1.21.0
  ([#9408](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9408))
- Add semconv to alpha bom
  ([#9425](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9425))

### 🛠️ Bug fixes

- Ensure .class files aren't present in the resources library MR jar
  ([#9245](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9245))
- Fixed getDefinedPackage lookup for OpenJ9 (8)
  ([#9272](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9272))
- Ignore aws sdk v2 presign requests
  ([#9275](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9275))
- Add logging timestamp for log4j1 appender instrument
  ([#9309](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9309))
- Fix VerifyError with kotlin @WithSpan instrumentation
  ([#9313](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9313))
- Fix serializing key to string in Lettuce instrumentation
  ([#9347](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9347))
- Auto-instrumentation with JMX not working without a trigger
  ([#9362](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9362))
- Return default DbInfo when connection is null
  ([#9413](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9413))
- Fix instrumentation for reactor kafka 1.3.21
  ([#9445](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9445))

## Version 1.29.0 (2023-08-17)

### Migration notes

- `NetClientAttributesExtractor` and `NetServerAttributesExtractor`
  have been deprecated
  ([#9165](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9165),
  [#9156](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9156))
- `HttpClientAttributesGetter` now extends `NetClientAttributesGetter`
  and `HttpServerAttributesGetter` extends `NetServerAttributesGetter`
  ([#9015](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9015),
  [#9088](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9088))
- A couple of Spring starter configuration options have been renamed to match Java agent options:
  - `otel.springboot.httpclients.enabled` -> `otel.instrumentation.spring-webmvc.enabled`
    or `otel.instrumentation.spring-webmvc.enabled` depending on the underlying http client
  - `otel.springboot.aspects.enabled` -> `otel.instrumentation.annotations.enabled`
    ([#8950](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8950))
- Previously deprecated suppression key `executor` was removed from executors module,
  the new suppression key is `executors`
  ([#9064](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9064))

### 🌟 New javaagent instrumentation

- Ktor
  ([#9149](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9149))

### 🌟 New library instrumentation

- Elasticsearch rest client
  ([#8911](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8911))

### 📈 Enhancements

- Include OpenTelemetry logging appenders in the Spring Starter
  ([#8945](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8945))
- Support RPC metrics under "stable" http semconv opt-in
  ([#8948](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8948))
- Support the `http.request.method_original` attribute under "stable" semconv opt-in
  ([#8779](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8779))
- Make `server.socket.*` attributes on the HTTP server side opt-in
  ([#8747](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8747))
- Fill additional db.\* attributes on DataSource#getConnection()
  ([#8966](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8966))
- Lettuce instrumentation - optimization to avoid extra toString()
  ([#8984](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8984))
- Allow overriding span name in spring web library instrumentation
  ([#8933](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8933))
- Implement HTTP resend spec for Reactor Netty (excl CONNECT spans)
  ([#8111](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8111))
- Set `process.runtime.jvm.system.cpu.load_1m` metric unit to `{run_queue_item}`
  ([#8777](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8777))
- Update elasticsearch instrumentation to work with latest version
  ([#9066](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9066))
- Reactor Netty: emit actual HTTP client spans on connection errors
  ([#9063](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9063))
- Rename `http.*.duration` to `http.*.request.duration` under "stable" semconv opt-in
  ([#9089](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9089))
- Snippet inject support for non-empty head tags
  ([#8736](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8736))
- Update network.protocol.version `2.0` -> `2` and `3.0` -> `3`
  ([#9145](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9145))
- @WithSpan support for kotlin coroutines
  ([#8870](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8870))

### 🛠️ Bug fixes

- Fix incompatibility between quarkus resteasy reactive and vertx-web instrumentations
  ([#8998](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8998))
- Fix `IllegalArgumentException` in `MetroServerSpanNaming`
  ([#9075](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9075))
- Fix rector netty instrumentation under concurrency
  ([#9081](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9081))
- Improve grpc cancellation propagation
  ([#8957](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8957))
- Add missing timestamp for jboss logmanager instrumentation
  ([#9159](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9159))
- Handle kafka `METRIC_REPORTER_CLASSES_CONFIG` being set to a List
  ([#9155](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9155))
- Fix NullPointerException with Pulsar and SSL
  ([#9166](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9166))
- Netty 4.1: handle closing connection before the request completes
  ([#9157](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9157))
- Micrometer bridge: use app's thread context class loader for callbacks into app
  ([#9000](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9000))
- Fix context propagation in Executor#execute() for non-capturing lambdas
  ([#9179](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9179))
- Ensure reactor netty spans are ended in the order they were started
  ([#9203](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/9203))

## Version 1.28.0 (2023-07-12)

### Migration notes

- Rename HTTP configuration settings
  ([#8758](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8758))
  - `otel.instrumentation.http.capture-headers.client.request`
    → `otel.instrumentation.http.client.capture-request-headers`
  - `otel.instrumentation.http.capture-headers.client.response`
    → `otel.instrumentation.http.client.capture-response-headers`
  - `otel.instrumentation.http.capture-headers.server.request`
    → `otel.instrumentation.http.server.capture-request-headers`
  - `otel.instrumentation.http.capture-headers.server.response`
    → `otel.instrumentation.http.server.capture-response-headers`

### 📈 Enhancements

- Support latest armeria release
  ([#8745](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8745))
- Support latest mongo release
  ([#8785](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8785))
- Remove `server.{address,port}` from HTTP server metrics
  ([#8771](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8771))
- aws-sdk-2.2.: Support injection into SQS.SendMessageBatch message attributes
  ([#8798](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8798))
- Log4j and Logback appenders opt-in to using GlobalOpenTelemetry
  ([#8791](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8791))
- aws-sdk-2.2: SNS.Publish support with experimental messaging propagator flag
  ([#8830](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8830))
- support for adding baggage to log4j 2 ContextData
  ([#8810](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8810))
- Micrometer bridge: interpret no SLO config as no buckets advice
  ([#8856](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8856))
- Instrumentation for Elasticsearch 8+
  ([#8799](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8799))
- Add support for schemaUrls auto-computed from `AttributesExtrator`s
  ([#8864](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8864))
- Initialize appenders in the spring boot starter
  ([#8888](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8888))
- Support reactor-netty 1.0.34+
  ([#8922](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8922))
- Rename messaging operation "send" to "publish" per spec
  ([#8929](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8929))
- Extract query arguments without regex on lettuce 6
  ([#8932](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8932))

### 🛠️ Bug fixes

- Fix logging timestamp
  ([#8761](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8761))
- Minor fixes to the `server.*` attributes extrator
  ([#8772](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8772))
- Fix context leak on call to AmazonS3.generatePresignedUrl
  ([#8815](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8815))
- Fix exception when pulsar has multiple service addresses
  ([#8816](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8816))
- Fix NPE in aws instrumentation on duplicate TracingExecutionInterceptor
  ([#8896](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8896))
- (micrometer) don't add . to empty unit with prometheus naming conventions
  ([#8872](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8872))
- Set server span name for aborted requests in quarkus resteasy native
  ([#8891](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8891))
- Fix instrumentation of Azure SDK EventHubs library
  ([#8916](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8916))
- Fix http attributes of AWS SDK V2 instrumentation
  ([#8931](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8931))

## Version 1.27.0 (2023-06-14)

### Migration notes

- Jersey 3.0 instrumentation suppression keys have changed from `jaxrs-2.0` to `jaxrs-3.0`,
  and from `jersey-2.0` to `jersey-3.0`
  ([#8486](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8486))
- The `opentelemetry-runtime-metrics` artifact has been renamed and split into
  `opentelemetry-runtime-telemetry-java8` and `opentelemetry-runtime-telemetry-java17`
  ([#8165](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8165),
  [#8715](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8715))
- `InetSocketAddressNetServerAttributesGetter` and `InetSocketAddressNetClientAttributesGetter`
  have been deprecated
  ([#8341](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8341),
  [#8591](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8591))
- The new HTTP and network semantic conventions can be opted into using either the system
  property `otel.semconv-stability.opt-in` or the environment variable
  `OTEL_SEMCONV_STABILITY_OPT_IN`, which support two values:
  - `http` - emit the new, stable HTTP and networking attributes, and stop emitting the old
    experimental HTTP and networking attributes that the instrumentation emitted previously.
  - `http/dup` - emit both the old and the stable HTTP and networking attributes, allowing
    for a more seamless transition.
  - The default behavior (in the absence of one of these values) is to continue emitting
    the same HTTP and network semantic conventions that were emitted in `1.26.0`.
  - Note: this option will be removed later this year after the new HTTP and network
    semantic conventions are marked stable, at which time the Java instrumentation version
    will be bumped from 1.x to 2.0, and the old HTTP and network semantic conventions will
    no longer be supported.

### 🌟 New javaagent instrumentation

- Quarkus RESTEasy Reactive
  ([#8487](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8487))
- Reactor Kafka
  ([#8439](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8439),
  [#8529](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8529))

### 📈 Enhancements

- Use histogram advice in the Micrometer bridge
  ([#8334](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8334))
- Disable by default gauge-based histograms in the Micrometer bridge
  ([#8360](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8360))
- Specify ...jvm.gc.duration buckets using advice API
  ([#8436](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8436))
- Make spanKindExtractor configurable in Ktor instrumentations
  ([#8255](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8255))
- aws-sdk-2.2: Support non-X-Ray propagation for SQS
  ([#8405](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8405))
- Implement HTTP resend spec for OkHttp 3
  ([#7652](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7652))
- Use jakarta.servlet.error.exception request attribute on jetty11
  ([#8503](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8503))
- Provide spring-boot-autoconfigure configuration metadata
  ([#8516](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8516))
- Read AWS lambda tracing info from `com.amazonaws.xray.traceHeader` system property
  ([#8368](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8368))
- Skip not decorator check for classes in boot loader
  ([#8594](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8594))
- Change context propagation debug failures from error to warn
  ([#8601](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8601))
- JavaScript Snippet Injection Support Servlet 5
  ([#8569](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8569))
- Faster type matching
  ([#8525](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8525))
- Explicitly disable the logging exporter by default to override the upcoming SDK autoconfigure
  module change in 1.27.0 and preserve existing behavior
  ([#8647](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8647))
- Support otel.sdk.disabled in the spring boot starter
  ([#8602](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8602))
- Add OTLP log exporter to the OpenTelemetry Spring Starter
  ([#8493](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8493))
- Suppress Spring Actuator instrumentation when micrometer instrumentation is suppressed
  ([#8677](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8677))
- Replace "1" with the appropriate units and don't fall back to "1" if the unit is unknown
  ([#8668](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8668))
- Added setOpenTelemetry method to log4j appender
  ([#8231](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8231))

### 🛠️ Bug fixes

- Fix using logback mdc instrumentation along with SocketAppender
  ([#8498](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8498))
- Fix failure when kafka metrics reporter is set to an empty string
  ([#8523](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8523))
- Remove extra space from kubernetes client span name
  ([#8540](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8540))
- Fix jetty context leak
  ([#8552](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8552))
- Filter out scalar Mono/Flux instances
  ([#8571](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8571))
- End netty client span when channel is closed
  ([#8605](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8605))
- Unregistering jmx gc metrics on close
  ([#8650](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8650))
- Fix snippet injection ClassCastException
  ([#8701](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8701))
- Only instrument the actual Spring `TaskScheduler` implementations
  ([#8676](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8676))

## Version 1.26.0 (2023-05-11)

### Migration notes

- `java.util.concurrent` executors instrumentation suppression key has changed from `executor` to
  `executors`
  ([#8451](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8451))

### 🌟 New javaagent instrumentation

- Add instrumentation for vertx-sql-client
  ([#8311](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8311))

### 🌟 New library instrumentation

### 📈 Enhancements

- Make net.transport an optional attribute
  ([#8279](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8279))
- Introduce `@AddingSpanAttributes` annotation
  ([#7787](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7787))
- JavaScript snippet injection
  ([#7650](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7650))
- Map `peer.service` also from `net.sock.peer.name`
  ([#7888](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7888))
- Set up EarlyInitAgentConfig even earlier
  ([#8413](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8413))

### 🛠️ Bug fixes

- Fix nested http.route
  ([#8282](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8282))
- Fix undertow instrumentation with http pipelining
  ([#8400](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8400))
- Fix http pipelining on Grizzly
  ([#8411](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8411))
- Fix http pipelining on Netty 4.1 server
  ([#8412](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8412))
- Allow transforming classes with missing field types
  ([#8393](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8393))
- Fix reactor flux retry context leak
  ([#8456](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8456))

### 🧰 Tooling

- Introduce new incubating `InstrumenterBuilder` methods
  ([#8392](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8392))

## Version 1.25.1 (2023-04-27)

- Fix apache pulsar instrumentation missing from the Java agent
  ([#8378](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8378))

## Version 1.25.0 (2023-04-13)

### Migration notes

- Apache Pulsar instrumentation name is changed from `io.opentelemetry.apache-pulsar-2.8` to
  `io.opentelemetry.pulsar-2.8` and Apache Camel instrumentation name is changed from
  `io.opentelemetry.apache-camel-2.20` to `io.opentelemetry.camel-2.20`
  ([#8195](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8195))
- Mojarra instrumentation suppression key has changed from `mojarra` to `jsf-mojarra`
  and MyFaces instrumentation suppression key has changed from `myfaces` to `jsf-myfaces`
  ([#7811](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7811))

### 🌟 New javaagent instrumentation

- R2DBC
  ([#7977](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7977))
- Add JFR streaming metrics gatherer
  ([#7886](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7886))
- ZIO 2.0 instrumentation
  ([#7980](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7980))

### 🌟 New library instrumentation

- R2DBC
  ([#7977](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7977))
- Add JFR streaming metrics gatherer
  ([#7886](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7886))
- Add library instrumentation for java http client
  ([#8138](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8138))

### 📈 Enhancements

- Move X-Ray Env Variable propagation to span link instead of parent
  ([#7970](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7970))
- Reduce memory usage for ClassLoaderHasClassesNamedMatcher
  ([#7866](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7866))
- Remove password from db.user parsed from JDBC url
  ([#8106](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8106))
- Ignore appd agent classes
  ([#8065](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8065))
- Add http client metrics to apache http library instrumentation
  ([#8128](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8128))
- Instrument additional pulsar receive methods
  ([#8171](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8171))
- Support latest Hibernate 6 version
  ([#8189](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8189))
- Support spring boot service name detector when spring boot application is packaged in one jar
  ([#8101](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8101))
- Support parsing Spring boot service name when more than one yaml is defined
  ([#8006](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8006))
- Add option to capture logback key value pairs
  ([#8074](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8074))
- Bridge agent logs into application's slf4j logger
  ([#7339](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7339),
  [#8228](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8228))
- Better container ID parsing
  ([#8206](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8206))
- Pulsar batch receive instrumentation
  ([#8173](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8173))
- Improve compatibility with SecurityManager
  ([#7983](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7983))
- Instrument akka-http bindAndHandle
  ([#8174](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8174))
- Spring scheduling: run error handler with the same context as task
  ([#8220](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8220))
- Switch from http.flavor to net.protocol.\*
  ([#8131](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8131),
  [#8244](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8244))
- Support latest Armeria release
  ([#8247](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8247))
- Populate `process.command_args` for Java 9+ and improve `process.command_line` for Java 8
  ([#8130](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8130))

### 🛠️ Bug fixes

- Fix TracingCqlSession ClassCastException
  ([#8041](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8041))
- Kafka: avoid registering duplicate metrics reporter
  ([#8099](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8099))
- Prefix baggage key not value when adding it to logback mdc
  ([#8066](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8066))
- Fix error when using shardingsphere
  ([#8110](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8110))
- Fix order of cxf handlers to enable symmetric tracing around jaxws handler chain
  ([#8160](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8160))
- Fix javaagent armeria server instrumentation
  ([#8281](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8281))

### 🧰 Tooling

- Add HttpServerResponseCustomizer support for various servers
  ([#8094](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8094),
  [#8095](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8095),
  [#8265](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8265),
  [#8264](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8264),
  [#8273](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8273),
  [#8263](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8263),
  [#8274](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8274),
  [#8272](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8272))
- Add `removeJarVersionNumbers` build setting
  ([#8116](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8116))
- Add `disableShadowRelocate` build setting
  ([#8117](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8117))

## Version 1.24.0 (2023-03-15)

### Migration notes

### 🌟 New javaagent instrumentation

- Add Apache Pulsar client instrumentation
  ([#5926](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5926),
  [#7999](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7999),
  [#7943](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7943),
  [#8007](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8007))
- Add Jodd-Http instrumentation
  ([#7868](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7868))

### 🌟 New library instrumentation

- Add Ktor client instrumentation
  ([#7982](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7982),
  [#7997](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7997))
- Add Spring Webflux server instrumentation
  ([#7899](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7899))

### 📈 Enhancements

- Implement `messaging.kafka.*` attributes spec
  ([#7824](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7824),
  [#7860](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7860))
- Make RxJava2 instrumentation Android-friendly
  ([#7895](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7895))
- Support more semantic convention for RocketMQ trace
  ([#7871](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7871))
- Instrumenting cassandra executeReactive method
  ([#6441](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6441))
- Make the OpenTelemetry Logback appender work with GraalVM native images
  ([#7989](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7989))
- Add baggage to Logback MDC; controlled by a configuration flag
  ([#7892](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7892))
- Make the Spring Boot autoconfigure module work with Spring Boot 3
  ([#8028](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8028),
  [#8051](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8051))

### 🛠️ Bug fixes

- Handle JMX MBean attributes with embedded dots
  ([#7841](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7841))
- Fix `ClassCastException` when using `-Dotel.jmx.target.system=tomcat`
  ([#7884](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7884))
- Fix NPE in the AWS SDK 2 instrumentation when request instrumentation is suppressed
  ([#7953](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7953))
- Fix Kotlin coroutine context propagation
  ([#7879](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7879))
- Fix the JAX-RS annotation instrumentation on Open Liberty
  ([#7890](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7890))
- Fix an `AbstractMethodError` in the Logback instrumentation
  ([#7967](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7967))
- Fix NPE in the RabbitMQ instrumentation
  ([#8021](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8021))
- Fix JMX metrics usage examples
  ([#7877](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7877))

### 🧰 Tooling

- Remove deprecated `instrumentation-api-semconv` code
  ([#7838](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7838))
- Look up helper class bytes when they are needed
  ([#7839](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7839))
- Run smoke tests using Open Liberty 21.0.0.12 and 22.0.0.12
  ([#7878](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7878),
  [#7857](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7857))
- Add additional groovy script classloaders to ignore list.
  ([#7460](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7460))
- Make AggregationTemporality configurable for `OtlpInMemoryMetricExporter` in
  the `agent-for-testing` module
  ([#7904](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7904))
- Upgrade to gradle 8.0.2
  ([#7910](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7910),
  [7978](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7978))
- Replace the test-sets plugin with Gradle test suites
  ([#7930](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7930),
  [#7933](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7933),
  [#7932](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7932),
  [#7931](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7931),
  [#7929](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7929),
  [#7946](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7946),
  [#7945](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7945),
  [#7944](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7944),
  [#7943](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7943),
  [#7942](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7942),
  [#7928](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7928),
  [#7951](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7951))
- Add a utility for tracking HTTP resends
  ([#7986](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7986))
- Remove deprecated `messaging.url` attribute from messaging getter
  ([#8008](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8008))
- Add protocol name&version to net attribute getters
  ([#7994](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7994))
- Test http client captured headers
  ([#7993](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7993))
- Improve compatibility with other agents
  ([#7916](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7916))
- Share timer class used by messaging instrumentations
  ([#8009](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8009))
- Convert groovy tests to java
  ([#7976](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7976),
  [#7975](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7975),
  [#7912](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7912))
- Check that extracting extension jar doesn't escape designated directory
  ([#7908](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7908))
- Assert user agent when it is present in HTTP client tests
  ([#7918](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7918))
- Update the OpenTelemetry SDK version to 1.24.0
  ([#8027](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8027))
- Provide ability to add HTTP server response headers, with Tomcat implementation
  ([#7990](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7990))

## Version 1.23.0 (2023-02-16)

### Migration notes

- HTTP span names are now `"{http.method} {http.route}"` instead of just `"{http.route}"`,
  reflecting the recent change in the HTTP semantic conventions
  ([#7730](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7730))
- Added the base version into library package names to make room for other base versions
  without breaking backwards compatibility in the future once these artifacts are declared stable
  ([#7608](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7608),
  [#7752](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7752),
  [#7764](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7764))
  - `io.opentelemetry.instrumentation.spring.web.SpringWebTelemetry`
    → `io.opentelemetry.instrumentation.spring.web.v3_1.SpringWebTelemetry`
  - `io.opentelemetry.instrumentation.spring.webflux.SpringWebfluxTelemetry`
    → `io.opentelemetry.instrumentation.spring.webflux.v5_0.SpringWebfluxTelemetry`
  - `io.opentelemetry.instrumentation.spring.integration.SpringIntegrationTelemetry`
    → `io.opentelemetry.instrumentation.spring.integration.v4_1.SpringIntegrationTelemetry`
  - `io.opentelemetry.instrumentation.logback.v1_0.OpenTelemetryAppender`
    → `io.opentelemetry.instrumentation.logback.mdc.v1_0.OpenTelemetryAppender`
  - `io.opentelemetry.instrumentation.apachedbcp.ApacheDbcpTelemetry`
    → `io.opentelemetry.instrumentation.apachedbcp.v2_0.ApacheDbcpTelemetry`
  - `io.opentelemetry.instrumentation.c3p0.C3p0Telemetry`
    → `io.opentelemetry.instrumentation.c3p0.v0_9.C3p0Telemetry`
  - `io.opentelemetry.instrumentation.graphql.GraphQLTelemetry`
    → `io.opentelemetry.instrumentation.graphql.v12_0.GraphQLTelemetry`
  - `io.opentelemetry.instrumentation.guava.GuavaAsyncOperationEndStrategy`
    → `io.opentelemetry.instrumentation.guava.v10_0.GuavaAsyncOperationEndStrategy`
  - `io.opentelemetry.instrumentation.hikaricp.HikariTelemetry`
    → `io.opentelemetry.instrumentation.hikaricp.v3_0.HikariTelemetry`
  - `io.opentelemetry.instrumentation.kafkaclients.KafkaTelemetry`
    → `io.opentelemetry.instrumentation.kafkaclients.v2_6.KafkaTelemetry`
  - `io.opentelemetry.instrumentation.oracleucp.OracleUcpTelemetry`
    → `io.opentelemetry.instrumentation.oracleucp.v11_2.OracleUcpTelemetry`
  - `io.opentelemetry.instrumentation.ratpack.RatpackTelemetry`
    → `io.opentelemetry.instrumentation.ratpack.v1_7.RatpackTelemetry`
  - `io.opentelemetry.instrumentation.reactor.ContextPropagationOperator`
    →` io.opentelemetry.instrumentation.reactor.v3_1.ContextPropagationOperator`
  - `io.opentelemetry.instrumentation.viburdbcp.ViburTelemetry`
    → `io.opentelemetry.instrumentation.viburdbcp.v11_0.ViburTelemetry`
- Several instrumentation scope names have been fixed
  ([#7632](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7632))
  - `io.opentelemetry.cxf-jaxrs-3.2` → `io.opentelemetry.jaxrs-2.0-cxf-3.2`
  - `io.opentelemetry.jersey-2.0` → `io.opentelemetry.jaxrs-2.0-jersey-2.0`
    or `io.opentelemetry.jaxrs-3.0-jersey-3.0` as appropriate
  - `io.opentelemetry.resteasy-3.0` → `io.opentelemetry.jaxrs-2.0-resteasy-3.0`
  - `io.opentelemetry.resteasy-3.1` → `io.opentelemetry.jaxrs-2.0-resteasy-3.1`
  - `io.opentelemetry.resteasy-6.0` → `io.opentelemetry.jaxrs-3.0-resteasy-6.0`
  - `io.opentelemetry.jws-1.1` → `io.opentelemetry.jaxws-jws-api-1.1`
  - `io.opentelemetry.vertx-kafka-client-3.5` → `io.opentelemetry.vertx-kafka-client-3.6`
  - `io.opentelemetry.hibernate-4.3` → `io.opentelemetry.hibernate-procedure-call-4.3`
- All methods in all `*Getter` classes in `instrumentation-api-semconv` have been renamed
  to use the `get*()` naming scheme
  ([#7619](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7619))
- Return interfaces instead of concrete implementations in `instrumentation-api-semconv`
  ([#7658](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7658))

### 📈 Enhancements

- Support Spring Web 6 in library instrumentation
  ([#7551](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7551))
- Add gRPC request metadata instrumentation
  ([#7011](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7011))
- Pass context to content length http metrics meters
  ([#7506](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7506))
- Update SQL span name for procedures
  ([#7557](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7557))
- Ratpack services OpenTelemetry
  ([#7477](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7477))
- Ignore janino classloader
  ([#7710](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7710))
- Improve type resolution cache for classes in java package
  ([#7714](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7714))
- End netty client span before callbacks
  ([#7737](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7737))
- Support slf4j to log4j2
  ([#7656](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7656))
- Add `net.host.port` to the `http.server.active_requests` metric
  ([#7757](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7757))
- Allow JDBC library instrumentation to use a custom OpenTelemetry instance to be more DI
  (e.g. Spring Boot) friendly
  ([#7697](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7697))
- Dubbo: don't create spans for calls inside the same jvm
  ([#7761](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7761))
- Bridge OpenTelemetry metrics batch API
  ([#7762](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7762))
- Support Spring Boot 3 in autoconfigure module
  ([#7784](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7784))
- Change Spring Scheduling to not capture span for one-time jobs (only repeated jobs)
  ([#7760](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7760))
- Add instrumentation for hibernate 6
  ([#7773](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7773))
- Put `http.route` attribute onto `http.server.duration` on Play framework request processing
  ([#7801](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7801))
- Add Jakarta JSF 3.0+ instrumentation
  ([#7786](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7786))
- Capture `net.sock.peer.addr` more reliably in grpc client instrumentation
  ([#7742](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7742))

### 🛠️ Bug fixes

- Fix potential startup failure
  ([#7567](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7567))
- Fix NoClassDefFoundError happening when snakeyaml is used on a custom JRE
  ([#7598](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7598))
- Fix inconsistent handling of `net.peer.port` in HTTP instrumentations
  ([#7618](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7618))
- Fix concurrency issue in OpenTelemetryDriver
  ([#7628](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7628))
- Fix ClassCastException with redisson batch with atomic write option
  ([#7743](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7743))
- Ensure kafka configuration remains serializable
  ([#7754](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7754),
  [#7789](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7789))

## Version 1.22.1 (2023-01-14)

- Fix potential startup failure
  ([#7567](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7567))

## Version 1.22.0 (2023-01-12)

### 📈 Enhancements

- Add resource injection for getResourceAsStream
  ([#7476](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7476))
- GRPC: Adds peer socket address when the client call is ready
  ([#7451](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7451))
- Make OpenTelemetryAppender.Builder public
  ([#7521](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7521))
- Disable internal TaskScheduler spans in Spring Kafka instrumentation
  ([#7553](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7553))
- Support Spring Web MVC in library instrumentation
  ([#7552](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7552))
- Instrument JMS 3.0 (Jakarta)
  ([#7418](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7418))
- Shade `application.io.opentelemetry` in agent extension class loader
  ([#7519](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7519))
- Use new reactor contextWrite when available (from reactor 3.4.0)
  ([#7538](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7538))
- Make config file available in early agent initialization phase
  ([#7550](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7550))
- Support Spring JMS 6.0
  ([#7438](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7438))

### 🛠️ Bug fixes

- Preserve original exception in jetty http client wrappers
  ([#7455](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7455))
- Propagate original exception through kafka wrapper
  ([#7452](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7452))
- Fix class file load error when using spring-guice together with spring-web instrumentation
  ([#7447](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7447))
- Fix NPE in servlet AsyncListener on OpenLiberty
  ([#7498](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7498))

### 🧰 Tooling

- Muzzle logs should be logged using the io.opentelemetry.\* logger name
  ([#7446](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7446))

## Version 1.21.0 (2022-12-13)

### 📈 Enhancements

- Remove deprecated HTTP semconv code
  ([#7259](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7259))
- Rocketmq 5: set context for async callback
  ([#7238](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7238))
- HTTP semconv: filter out default peer/host ports
  ([#7258](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7258))
- Allow multiple YAML configuration files for JMX rules
  ([#7284](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7284))
- OpenTelemetryDriver better support for native images
  ([#7089](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7089))
- Support Spring Kafka 3
  ([#7271](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7271))
- Add instrumentation for opentelemetry-extension-kotlin
  ([#7341](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7341))
- Populate `messaging.kafka.message.offset` in all kafka instrumentations
  ([#7374](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7374))
- More flexible cgroupv2 container id parsing (and podman support)
  ([#7361](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7361))
- Instrument spring-web 6 & spring-webmvc 6
  ([#7366](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7366))
- Change log4j MapMessage attribute names
  ([#7397](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7397))
- Don't call Thread#setContextClassLoader()
  ([#7391](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7391))

### 🛠️ Bug fixes

- Webflux instrumentation doesn't capture `http.status_code` in some cases
  ([#7251](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7251))
- Clean WeakConcurrentMap from background thread
  ([#6240](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6240))
- Update gwt rpc span from INTERNAL to SERVER
  ([#7342](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7342))
- JMXMetricInsight should log nothing at INFO level
  ([#7367](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7367))
- Fix NullPointerException when uri is null
  ([#7387](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7387))
- Agent context storage wrapper should not override other wrappers
  ([#7355](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7355))
- Do not install GC metrics when GarbageCollectionNotificationInfo is not available
  ([#7405](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7405))
- Fix connection pool timeouts unit
  ([#7404](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7404))

### 🧰 Tooling

- Allow disabling muzzle checks for specific methods
  ([#7289](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7289))

## Version 1.20.2 (2022-11-22)

### 🛠️ Bug fixes

- Fix the boms
  ([#7252](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7252))

## Version 1.20.1 (2022-11-19)

### 📈 Enhancements

- Update SDK version from 1.19.0 to 1.20.1
  ([#7223](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7223))

## Version 1.20.0 (2022-11-17)

Instrumentation annotations module is declared stable in this release
(`io.opentelemetry.instrumentation:opentelemetry-instrumentation-annotations:1.20.0`).

### Migration notes

- Renamed configuration property `otel.instrumentation.kafka.client-propagation.enabled` to
  `otel.instrumentation.kafka.producer-propagation.enabled` and update code so that it only affects
  producer propagation
  ([#6957](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6957))
- Deprecated RocketMQ configuration property `otel.instrumentation.rocketmq-client.propagation`
  ([#6958](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6958))
- Deprecated `HttpServerAttributesExtractor#create(HttpServerAttributesGetter)` and
  `HttpServerAttributesExtractor#builder(HttpServerAttributesGetter)`
  ([#7020](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7020))
- Renamed annotation instrumentation property name for the recent
  `opentelemetry-instrumentation-annotations` package from
  `otel.instrumentation.opentelemetry-annotations.exclude-methods` to
  `otel.instrumentation.opentelemetry-instrumentation-annotations.exclude-methods`
  ([#7196](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7196))

### 🌟 New javaagent instrumentation

- OpenSearch 1.x and 2.x
  ([#6998](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6998))
- JMX Metric Insight
  ([#6573](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6573))

### 📈 Enhancements

- Add meter version to runtime metrics
  ([#6874](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6874))
- Auto-detect service name based on the jar name
  ([#6817](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6817))
- okhttp: run our interceptor before other interceptors
  ([#6997](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6997))
- Implement producer part of RocketMQ new client instrumentation
  ([#6884](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6884))
- Ignore presto-jdbc shaded okhttp3 connection pool.
  ([#7031](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7031))
- Record memory usage after garbage collection
  ([#6963](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6963))
- Ignore trino shaded okhttp pool
  ([#7114](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7114))
- Ignore Nashorn's class loader for performance reasons
  ([#7116](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7116))
- Add gRPC library configuration for additionalServerExtractors
  ([#7155](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7155))
- Implement consumer part of rocketmq new client instrumentation
  ([#7019](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7019))
- Support cgroup v2
  ([#7167](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7167))
- Replace `runtime.jvm.gc.time` / `runtime.jvm.gc.count` metrics with
  `process.runtime.jvm.gc.duration` histogram
  ([#6964](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6964))

### 🛠️ Bug fixes

- End reactor-netty HTTP client span properly on `Mono#timeout()`
  ([#6891](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6891))
- Capture net.host.name for netty
  ([#6892](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6892))
- 6929 - fixing unit for runtime.jvm.gc.count
  ([#6930](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6930))
- fix spring-webflux cast to PathPattern throws ClassCastException
  ([#6872](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6872))
- Fix metric units
  ([#6931](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6931))
- Fix RocketMQ ClassCastException on hook conflict
  ([#6940](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6940))
- Handle UnsupportedClassVersionError in ServiceLoader on jdk9
  ([#7090](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7090))
- Avoid NPE when DirectWithAttributesChannel class is not available
  ([#7133](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7133))

### 🧰 Tooling

- Revert removing the mavenCentral repo from the muzzle check plugin
  ([#6937](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6937))
- Make java.sql classes available to the agent and extensions
  ([#7038](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7038))

## Version 1.19.2 (2022-11-02)

### 🛠️ Bug fixes

- Bring back two public methods in `opentelemetry-instrumentation-api-semconv` that were mistakenly
  removed in v1.19.1 without a deprecation cycle
  ([#7020](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/7020))

## Version 1.19.1 (2022-10-19)

### 🛠️ Bug fixes

- Capture `net.host.name` on netty SERVER spans
  ([#6892](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6892))

## Version 1.19.0 (2022-10-13)

### Migration notes

- Deprecated `HttpServerAttributesGetter.serverName()`, and removed `http.host` and
  `http.server_name` attributes
  ([#6709](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6709))
- Removed previously deprecated configuration flags (see previous release notes for deprecations)
  ([#6771](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6771))
- The restlet-1 instrumentation name has changed from `restlet-1.0` to `restlet-1.1`
  ([#6106](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6106))

### 🌟 New library instrumentation

- Netty 4.1
  ([#6820](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6820))

### 📈 Enhancements

- Move in resource providers from core repo
  ([#6574](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6574))
- Propagate client span context in doOnRequest
  ([#6621](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6621))
- Update attribute key of rocketmq's message tag to use name from semantic conventions
  (`messaging.rocketmq.message_tag`)
  ([#6677](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6677))
- Avoid muzzle matcher warning for the spring-boot-actuator-autoconfigure instrumentation
  ([#6695](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6695))
- Add marker attribute for Log4j 2
  ([#6680](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6680))
- Add marker attribute for Logback
  ([#6652](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6652))
- Add daemon attribute to process.runtime.jvm.threads.count
  ([#6635](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6635))
- Link JMS receive span with the producer span
  ([#6804](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6804))
- Link RabbitMQ receive span with the producer span
  ([#6808](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6808))
- Run context customizers before span start instead of after
  ([#6634](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6634))
- Strip sensitive data from the url
  ([#6417](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6417))
- Extract `net.peer.{name,port}` on start for CLIENT spans
  ([#6828](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6828))

### 🛠️ Bug fixes

- Fix scheduled job experimental attributes property
  ([#6633](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6633))
- Fix AutoConfigurationCustomizer.addPropertiesSupplier not taking into account configuration-file
  ([#6697](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6697))
- Fix Dubbo NPE and trace propagation issue
  ([#6640](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6640))
- Fix directory separator in ProcessResource attributes
  ([#6716](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6716))
- Fix instrumentation for tomcat 10.1.0
  ([#6766](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6766))
- Fix instrumentation name for jaxrs-2.0-annotations
  ([#6770](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6770))
- Fix instrumentation for vert.x 4.3.4
  ([#6809](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6809))
- Fix Restlet v2 `Message#getAttributes` calls
  ([#6796](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6796))
- Guard against null HttpContext
  ([#6792](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6792))

## Version 1.18.0 (2022-09-14)

The `opentelemetry-instrumentation-api` artifact is declared stable in this release.

### Migration notes

- There were a few late-breaking changes in `opentelemetry-instrumentation-api`, prior to it being
  declared stable:
  - `InstrumenterBuilder.addAttributesExtractors(AttributesExtractor...)` was removed, use instead
    `addAttributesExtractors(AttributesExtractor)` or
    `addAttributesExtractors(Iterable<AttributesExtractor>)`
  - `SpanLinksExtractor.extractFromRequest()` was removed, use instead manual extraction
  - `ErrorCauseExtractor.jdk()` was renamed to `ErrorCauseExtractor.getDefault()`
  - `ClassNames` utility was removed with no direct replacement
- The deprecated `io.opentelemetry.instrumentation.api.config.Config` and related classes
  have been removed
  ([#6501](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6501))
- Net attributes getters were updated to reflect latest specification changes
  ([#6503](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6503))
- The deprecated `Ordered` interface was removed from the `opentelemetry-javaagent-extension-api`,
  use instead the `Ordered` interface from `opentelemetry-sdk-extension-autoconfigure-spi`
  ([#6589](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6589))

### 📈 Enhancements

- Add Spring Boot service name guesser / ResourceProvider
  ([#6516](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6516))
- Move micrometer shim library instrumentation back
  ([#6538](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6538))
- Add grpc status code to metrics attrs
  ([#6556](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6556))
- Add mongo sanitization configuration
  ([#6541](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6541))
- Add kafka client metrics to the javaagent instrumentation
  ([#6533](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6533))
- Add experimental span attribute job.system
  ([#6586](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6586))
- Add code attributes for Logback
  ([#6591](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6591))
- Reactor instrumentation: do not make root context current
  ([#6593](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6593))

### 🛠️ Bug fixes

- Fix default-enabled config
  ([#6491](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6491))
- Fix new jdbc javaagent config
  ([#6492](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6492))
- Fix jaxrs async instrumentation race
  ([#6523](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6523))
- Fix spring webmvc instrumentation name
  ([#6557](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6557))
- Fix spring boot `@WithSpan` handling
  ([#6619](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6619))

## Version 1.17.0 (2022-08-18)

### Migration notes

- The `@WithSpan` and `@SpanAttribute` annotations has been moved from the
  `io.opentelemetry:opentelemetry-extension-annotations` artifact to the
  `io.opentelemetry.instrumentation:opentelemetry-instrumentation-annotations` in order to live and
  evolve alongside the instrumentation itself. The instrumentation will continue to support the old
  artifact for backwards compatibility, but new annotation-based features will only be built out and
  supported with the new annotation artifact.
- `InstrumenterBuilder.newInstrumenter()` is renamed to `InstrumenterBuilder.buildInstrumenter()`
  ([#6363](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6363))
- `io.opentelemetry.instrumentation.api.config.Config` is deprecated
  ([#6360](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6360))
- `HttpCommonAttributesGetter.requestContentLengthUncompressed()` and
  `responseContentLengthUncompressed` are deprecated
  ([#6383](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6383))
- Ktor 2.0 instrumentation name is changed from `io.opentelemetry.ktor-1.0` to
  `io.opentelemetry.ktor-2.0`
  ([#6452](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6452))
- `io.opentelemetry.opentelemetry-annotations-1.0` instrumentation name is changed to
  `io.opentelemetry.opentelemetry-instrumentation-annotations-1.16`
  ([#6450](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6450))
- Liberty instrumentation names are changed from `io.opentelemetry.liberty` and
  `io.opentelemetry.liberty-dispatcher` to `io.opentelemetry.liberty-20.0` and
  `io.opentelemetry.liberty-dispatcher-20.0`
  ([#6456](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6456))
- The 2-arg variant of HttpCommonAttributesGeter#statusCode() is deprecated
  ([#6466](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6466))
- The `opentelemetry-spring-starter` artifact has been renamed to
  `opentelemetry-spring-boot-starter`, the `opentelemetry-zipkin-exporter-starter` artifact has been
  renamed to `opentelemetry-zipkin-spring-boot-starter`, and the
  `opentelemetry-zipkin-exporter-starter` artifact has been renamed to
  `opentelemetry-zipkin-spring-boot-starter`
  ([#6453](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6453))
- Update net semantic convention changes based on recent specification changes:
  `net.peer.ip` renamed to `net.sock.peer.addr`, `net.host.ip` renamed to `net.sock.host.addr`,
  `net.peer.name` renamed to `net.sock.peer.name` for socket-level instrumentation,
  and `NetClientAttributesGetter.peerIp()`, `NetServerAttributesGetter.peerIp()`, and
  `NetServerAttributesGetter.peerPort()` are deprecated
  ([#6268](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6268))

### 📈 Enhancements

- Move buffer pool metrics out of experimental
  ([#6370](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6370))
- Add code attributes to several instrumentations
  ([#6365](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6365))
- Add http.client|server.request|response.size metrics
  ([#6376](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6376))
- Add Kafka instrumentation to the Spring Boot starter
  ([#6371](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6371))
- Extract HTTP request & response content length from headers
  ([#6415](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6415))
- Support DataDirect and Tibco Jdbc URLs
  ([#6420](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6420))
- Set http.route in spring-autoconfigure webmvc instrumentation
  ([#6414](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6414))
- Grizzly: capture all matching request & response headers
  ([#6463](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6463))
- Capture messaging header value as span attribute
  ([#6454](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6454))
- Add JDBC-specific sanitizer property
  ([#6472](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6472))

### 🛠️ Bug fixes

- Fix duplicate spans for Quarkus gRPC server
  ([#6356](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6356))
- Update Kafka library instrumentation to support version 3.0.0 and later
  ([#6457](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6457))
- Mongodb: avoid duplicate tracing
  ([#6465](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6465))
- Fix netty instrumentation NoSuchElementException
  ([#6469](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6469))

## Version 1.16.0 (2022-07-19)

### Migration notes

- Config has been replaced by ConfigProperties in Javaagent extensions SPIs
- The deprecated TimeExtractor has been removed
- The `opentelemetry-instrumentation-api-annotation-support` artifact has been renamed to
  `opentelemetry-instrumentation-annotation-support`
- The `opentelemetry-annotations` instrumentation suppression key has been renamed to
  `opentelemetry-extension-annotations`
- The 'otel.javaagent.experimental.use-noop-api' flag has been removed, as this capability is now
  available via the `otel.experimental.sdk.enabled` flag

### 🌟 New javaagent instrumentation

- C3P0 connection pool metrics
  ([#6174](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6174))
- JVM buffer pool metrics
  ([#6177](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6177))
- Kafka client metrics
  ([#6138](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6138))
- dropwizard-metrics to OpenTelemetry metrics bridge
  ([#6259](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6259))

### 🌟 New library instrumentation

- C3P0 connection pool metrics
  ([#6174](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6174))
- JVM buffer pool metrics
  ([#6177](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6177))
- Kafka client metrics
  ([#6138](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6138))
- Add metrics & micrometer support to spring-boot-autoconfigure
  ([#6270](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6270))
- Spring Kafka library instrumentation
  ([#6283](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6283))

### 📈 Enhancements

- Update GraphQL instrumentation to match spec
  ([#6179](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6179))
- Make rpc.grpc.status_code required
  ([#6184](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6184))
- Always pass Context when recording HttpServerMetrics
  ([#6223](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6223))
- Capture enduser.id in servlet instrumentation
  ([#6225](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6225))
- Support metric view configuration file in the Javaagent
  ([#6228](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6228))
- Aws sdk2 sqs context propagation
  ([#6199](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6199))
- More Spring JMS support
  ([#6308](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6308))
- Hikaricp: Avoid registering duplicate metrics
  ([#6325](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6325))

### 🛠️ Bug fixes

- Fix liberty net.peer.port
  ([#6274](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6274))

## Version 1.15.0 (2022-06-16)

### Migration notes

- The `opentelemetry-jboss-logmanager-1.1` artifact has been renamed to
  `opentelemetry-jboss-logmanager-appender-1.1`
- The play instrumentation name has changed from `play` to `play-mvc`
  ([#6106](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6106))
- The vertx-http-client instrumentation name has changed from `vertx-client` to `vertx-http-client`
  ([#6106](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6106))
- The metric `process.runtime.java.memory.max` has been renamed
  to `process.runtime.java.memory.limit`
  ([#6161](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6161))

### 🌟 New javaagent instrumentation

- JVM classes metrics
  ([#6069](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6069))
- JVM threads metrics
  ([#6070](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6070))
- Vibur DBCP connection pool metrics
  ([#6092](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6092))
- tomcat-jdbc connection pool metrics
  ([#6102](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6102))
- JVM cpu metrics
  ([#6107](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6107))
- Oracle UCP connection pool metrics
  ([#6099](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6099))
- Apache DBCP2 datasource metrics
  ([#6175](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6175))
- Add instrumentation for JAX-RS 3.0
  ([#6136](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6136))

### 🌟 New library instrumentation

- JVM classes metrics
  ([#6069](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6069))
- JVM threads metrics
  ([#6070](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6070))
- Vibur DBCP connection pool metrics
  ([#6092](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6092))
- tomcat-jdbc connection pool metrics
  ([#6102](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6102))
- JVM cpu metrics
  ([#6107](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6107))
- Oracle UCP connection pool metrics
  ([#6099](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6099))
- Apache DBCP2 datasource metrics
  ([#6175](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6175))

### 📈 Enhancements

- Enable grizzly instrumentation by default
  ([#6049](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6049))
- Instrumentation for redisson 3.17.2+
  ([#6096](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6096))
- Instrumentation for jboss-logmanager getMdcCopy()
  ([#6112](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6112))
- Allow specifying a comma separated list of extensions
  ([#6137](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6137))

### 🛠️ Bug fixes

- Fix redisson ClassCastException
  ([#6054](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6054))
- Fix debug logging
  ([#6085](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6085))
- HttpURLConnection instrumentation can capture wrong http.method
  ([#6053](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6053))
- fix bug: get return type in a wrong way for method instrumentation
  ([#6118](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6118))
- Show correct runnable name in spring scheduling actuator
  ([#6140](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6140))
- Fix ClassCastException in JDBC instrumentation
  ([#6088](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6088))

### 🧰 Tooling

- Remove TimeExtractor and use internal API for setting start/end timestamps
  ([#6051](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6051))
- Change SpanStatusExtractor to use a builder that can set status description
  ([#6035](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6035))
- Make gRPC metadata available to AttributeExtractors
  ([#6125](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6125))

## Version 1.14.0 (2022-05-17)

### Migration notes

- The `opentelemetry-log4j-appender-2.16` artifact has been renamed to
  `opentelemetry-log4j-appender-2.17`
- The `opentelemetry-log4j-context-data-2.16-autoconfigure` artifact has been renamed to
  `opentelemetry-log4j-context-data-2.17-autoconfigure`
- Micrometer library instrumentation has been removed as it has been moved to the core repo and
  is now published under `io.opentelemetry:opentelemetry-micrometer1-shim`
- The rxjava javaagent instrumentation names for suppression have changed to `rxjava`
- `AgentListener#beforeAgent()` has been deprecated, as it is not expect to be needed by extensions
  authors
- `ConfigPropertySource` has been deprecated in favor of `ConfigCustomizer`
- Several changes in the Instrumentation API
  - `RequestMetrics` has been renamed to `OperationMetrics`
  - `RequestListener` has been renamed to `OperationListener`
  - `ErrorCauseExtractor#extractCause()` has been renamed to `extract()`
  - `ContextCustomizer` and `RequestListener` `start()`/`end()` methods have been renamed to
    `onStart()`/`onEnd()`
- The `opentelemetry-javaagent-instrumentation-api` artifact has been merged into the
  `opentelemetry-javaagent-extension-api` artifact

### 🌟 New javaagent instrumentation

- Add jboss-logmanager mdc support
  ([#5842](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5842))
- Spring-kafka single record instrumentation
  ([#5904](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5904))
- Add metrics instrumentation for grpc
  ([#5923](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5923))
- Add vertx-kafka-client instrumentation
  ([#5973](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5973),
  [#5982](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5982))
- Hide the GC runtime metrics behind an experimental config flag
  ([#5990](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5990))
- Add HikariCP connection pool metrics
  ([#6003](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6003))

### 🌟 New library instrumentation

- Add metrics instrumentation for grpc
  ([#5923](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5923))
- Add HikariCP library instrumentation
  ([#6023](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6023))

### 📈 Enhancements

- Enable span suppression by SpanKey by default
  ([#5779](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5779))
- record exception in dubbo high version
  ([#5892](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5892))
- Introduce LocalRootSpan (replacing ServerSpan)
  ([#5896](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5896))
- Add javaagent<->application context bridge for HttpRouteHolder
  ([#5838](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5838))
- Exclude spring temporary type matching class loader
  ([#5912](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5912))
- Load agent classes child first
  ([#5950](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5950))
- Avoid looking up annotation types during type matching
  ([#5906](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5906))
- Add an SPI for customizing Config just before it's set
  ([#6010](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6010))

### 🛠️ Bug fixes

- Fix duplicate class error on Android build
  ([#5882](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5882))
- Avoid npe in netty 4.1 instrumentation
  ([#5902](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5902))
- Fix logging exporter autoconfiguration issue
  ([#5928](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5928))
- fix NPE for commons-httpclient v3.1
  ([#5949](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5949))
- Exclude duplicate project classes from inst/
  ([#5957](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5957))
- Ignore known problematic jdbc wrappers
  ([#5967](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5967))
- Fix default enabled for runtime and oshi metrics
  ([#5989](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5989))
- Mitigate against another kafka leak
  ([#6021](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/6021))

## Version 1.13.1 (2022-04-22)

### 🛠️ Bug fixes

- Fix duplicate class error on Android build
  ([#5882](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5882))
- Fix spring-kafka single record instrumentation
  ([#5904](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5904))

## Version 1.13.0 (2022-04-19)

### Migration notes

- Micrometer instrumentation is now automatically applied to spring-boot-actuator apps
- Some configuration properties have been renamed:
  - `otel.instrumentation.common.experimental.suppress-controller-spans`
    → `otel.instrumentation.common.experimental.controller-telemetry.enabled`
    (important: note that the meaning is inverted)
  - `otel.instrumentation.common.experimental.suppress-view-spans`
    → `otel.instrumentation.common.experimental.view-telemetry.enabled`
    (important: note that the meaning is inverted)
  - `otel.instrumentation.netty.always-create-connect-span`
    → `otel.instrumentation.netty.connection-telemetry.enabled`
  - `otel.instrumentation.reactor-netty.always-create-connect-span`
    → `otel.instrumentation.reactor-netty.connection-telemetry.enabled`
- Runtime memory metric names were updated to reflect
  [semantic conventions](https://github.com/open-telemetry/opentelemetry-specification/blob/v1.13.0/specification/metrics/semantic_conventions/runtime-environment-metrics.md#jvm-metrics)
- Micrometer library instrumentation has been deprecated as it has been moved to the core repo and
  is now published under `io.opentelemetry:opentelemetry-micrometer1-shim`
- Library instrumentation entry points have been renamed from `*Tracing` to `*Telemetry`

### 🌟 New javaagent instrumentation

- GraphQL
  ([#5583](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5583))
- JBoss Log Manager
  ([#5737](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5737))
- Apache HttpClient 5.x async client
  ([#5697](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5697))

### 🌟 New library instrumentation

- GraphQL
  ([#5583](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5583))
- Ktor 2
  ([#5797](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5797))

### 📈 Enhancements

- Elasticsearch rest client low cardinality span names
  ([#5584](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5584))
- Implement "Prometheus mode" for better micrometer->OTel->Prometheus support
  ([#5537](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5537))
- Apply micrometer instrumentation to spring-boot-actuator apps
  ([#5666](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5666))
- Sql sanitizer: handle double quoted table names
  ([#5699](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5699))
- Spring Boot Starter service-name is constant
  ([#5359](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5359))
- Update runtime memory metrics to reflect semantic conventions
  ([#5718](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5718))
- change rpc type in apache dubbo
  ([#5432](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5432))
- Rework context propagation to redisson async callback
  ([#5748](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5748))
- Resolve end strategy after WithSpan method instead of before.
  ([#5756](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5756))
- Allow scanning instrumented reactor publishers and only allow registe…
  ([#5755](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5755))
- Faster type matching
  ([#5724](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5724))
- Use UnsynchronizedAppenderBase as base class for our logback appender
  ([#5818](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5818))
- Do not set the http.route attribute in JSF instrumentations
  ([#5819](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5819))
- Use micrometer1-shim in micrometer javaagent instrumentation, deprecate library instrumentation
  ([#5820](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5820))
- Rename netty `always-create-connect-span` property to `connection-telemetry`
  ([#5834](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5834))
- Update the http.route attribute even for not sampled server spans
  ([#5844](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5844))

### 🛠️ Bug fixes

- Fix possible deadlock
  ([#5585](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5585))
- Prevent possible deadlock in downstream distro
  ([#5830](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5830))
- Limit problems from kafka iterator instrumentation thread context leak
  ([#5826](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5826))

### 🧰 Tooling

- Remove deprecated methods from instrumentation-api and library instrumentations
  ([#5575](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5575))
- Split out RpcAttributesGetter
  ([#5548](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5548))
- Run tests with jdk17
  ([#5598](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5598))
- Split out MessagingAttributesGetter
  ([#5626](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5626))
- Run Gradle and compile code with Java 17
  ([#5623](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5623))
- Rename library entrypoints to Telemetry
  ([#5624](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5624))
- Add InstrumenterBuilder.addRequestListener
  ([#5655](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5655))
- Simplify HttpUrlConnection instrumentation
  ([#5673](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5673))
- Convert all logging statements from slf4j to jul
  ([#5674](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5674))
- Allows passing an OpenTelemetry instance to registerObservers() methods.
  ([#5716](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5716))
- Make it possible to register multiple helper resources under the same…
  ([#5703](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5703))
- Split out instrumentation-api-semconv
  ([#5721](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5721))
- Move ClassNames & SpanNames to .util package
  ([#5746](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5746))
- Library instrumentation should read its version from a file
  ([#5692](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5692))
- Rename view and controller suppression config properties
  ([#5747](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5747))
- Deprecate AttributesExtractor#set() method
  ([#5749](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5749))
- Cleanup Config & ConfigBuilder API
  ([#5733](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5733))
- Instrumenter instrumentation version and schema url
  ([#5752](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5752))

## Version 1.12.1 (2022-03-17)

### 🛠️ Bug fixes

- Elasticsearch rest client low cardinality span name
  ([#5584](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5584))
- Fix possible deadlock
  ([#5585](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5585))

## Version 1.12.0 (2022-03-12)

### 🌟 New javaagent instrumentation

- Add Azure SDK instrumentation
  ([#5467](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5467))

### 📈 Enhancements

- Use repository interface name in spring data operation name
  ([#5352](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5352))
- Change the way Micrometer LongTaskTimer is bridged
  ([#5338](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5338))
- Updates to http.server_name
  ([#5369](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5369))
- Support forwarded proto field and x-forwarded-proto
  ([#5357](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5357))
- Remove server span peer name
  ([#5404](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5404))
- Add peer service support back to couchbase26
  ([#5451](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5451))
- Remove duplicative JAXRS HttpClient instrumentation
  ([#5430](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5430))
- Add experimental thread attributes for logs
  ([#5474](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5474))
- Add log4j 1.2 appender MDC capture
  ([#5475](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5475))
- Capture logback formatted message
  ([#5497](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5497))
- Add JBoss java.util.logging support
  ([#5498](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5498))
- Disable the messaging receive span telemetry by default
  ([#5500](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5500))
- Remove old experimental properties in CapturedHttpHeaders
  ([#5524](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5524))
- Avoid conflicts in Micrometer description mapping
  ([#5452](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5452))

### 🛠️ Bug fixes

- Fix another reverse lookup
  ([#5393](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5393))
- Regression in loading the prometheus exporter
  ([#5408](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5408))
- Fix muzzle failure on calls to primitive array clone
  ([#5405](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5405))
- Fix regression in spring-scheduling span name
  ([#5436](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5436))
- Fix android desugaring for HashMap.forEach
  ([#5468](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5468))
- Fix duplicate class definition of ContextDataProvider
  ([#5528](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5528))
- Do not propagate gRPC deadline when propagating OTel context via javaagent
  ([#5543](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5543))

### 🧰 Tooling

- Split out CodeAttributesGetter
  ([#5342](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5342))
- Add prometheus smoke test
  ([#5417](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5417))
- Set custom gRPC client/server span name extractor
  ([#5244](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5244))
- Split out DbClientAttributesGetter and SqlClientAttributesGetter
  ([#5354](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5354))
- Add builders for setting optional attributes on HTTP extractors
  ([#5347](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5347))
- Write http server tests in java
  ([#5501](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5501))
- Deprecate CapturedHttpHeaders and replace it with builder methods
  ([#5533](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5533))
- Update to Groovy 4
  ([#5532](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5532))

## Version 1.11.1 (2022-02-21)

### 🛠️ Bug fixes

- Regression in loading the prometheus exporter
  ([#5408](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5408))

## Version 1.11.0 (2022-02-11)

### Migration notes

- The previous release (1.10.0) deprecated the entire `io.opentelemetry.instrumentation.api.tracer`
  package in the `instrumentation-api` artifact, and the package was removed in this release.
- The javaagent `-slim` artifact has been dropped in this release, because the exporters are much
  smaller now and there is no longer a significant size difference between the `-slim` and default
  artifacts.
- The `opentelemetry-aws-lambda-1.0` has been split into two artifacts
  `opentelemetry-aws-lambda-core-1.0` and `opentelemetry-aws-lambda-events-2.2`.

### 🌟 New javaagent instrumentation

- Spring RMI
  instrumentation ([#5033](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5033))

### 🌟 New library instrumentation

- Ratpack
  httpclient ([#4787](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4787))

### 📈 Enhancements

- Add `http.route` to server spans where route was already being captured for span name
  ([#5086](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5086),
  [#5240](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5240),
  [#5242](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5242),
  [#5241](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5241),
  [#5239](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5239))
- Use RPC attributes from spec for AWS SDK
  ([#5166](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5166))
- SdkTracerProvider auto closed as separate Context Bean
  ([#5124](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5124)) (#5125)
- Support redisson 3.16.8+
  ([#5201](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5201))
- Support AWS SDK v1 request object subclasses.
  ([#5231](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5231))
- Remove slim artifact
  ([#5251](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5251))
- kotlinx-coroutines-reactor context propagation
  ([#5196](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5196))
- Log a warning whenever GlobalOpenTelemetry.set() is called
  ([#5264](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5264))
- Use `http.route` in `HttpServerMetrics`
  ([#5266](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5266))
- Use VirtualField for associating netty listener with wrapper
  ([#5282](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5282))
- Add code attributes to spring-scheduling spans
  ([#5306](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5306))
- Propagate context into redisson async callback
  ([#5313](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5313))
- Add max measurements to Micrometer Timer & DistributionSummary
  ([#5303](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5303))
- Make it possible to configure base time unit used by the Micrometer bridge
  ([#5304](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5304))
- Make HttpClientMetrics report low cardinality metrics
  ([#5319](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5319))
- Implement NamingConvention support in Micrometer bridge
  ([#5328](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5328))
- Add net.peer.name and net.peer.port attributes for grpc client span
  ([#5324](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5324))
- Split lambda instrumentation into core and events
  ([#5326](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5326))
- Add jaeger remote sampler to agent
  ([#5346](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5346))
- Weak cache optimization
  ([#5344](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5344))

### 🛠️ Bug fixes

- Several micrometer instrumentation fixes
  ([#5118](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5118))
- Fix serialisation exception on default lambda events
  ([#4724](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4724))
- NoSuchMethodError when using agent and modules (JPMS)
  ([#5169](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5169))
- Spring boot cloud gateway, context propagation broken
  ([#5188](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5188))
- Akka http server span names are always akka.request #3478
  ([#5150](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5150))
- Recover from duplicate class definition errors
  ([#5185](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5185))
- Fix serialization for quartz JobExecutionContext
  ([#5263](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5263))
- End jedis span when operation actually ends
  ([#5256](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5256))
- Enable oshi ProcessMetrics in javaagent
  ([#5281](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5281))
- Add missing return type matchers to the executor instrumentation
  ([#5294](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5294))
- Fix triggering of DNS lookup
  ([#5297](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5297))
- Avoid potential for reverse name lookup
  ([#5305](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5305))
- Fix WeakConcurrentMap memory leak
  ([#5316](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5316))
- AWS Lambda instrumentation requires jackson and lambda-events on the classpath
  ([#5326](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5326))

### 🧰 Tooling

- Convert InstrumentationTestRunner from interface to abstract class
  ([#5112](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5112))
- Parameterize VirtualField field type
  ([#5165](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5165))
- Remove old TraceUtils and use InstrumentationTestRunner#run\*Span() (almost) everywhere
  ([#5160](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5160))
- Remove deprecated tracer API
  ([#5175](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5175))
- Remove HttpServerTest#extraAttributes() method
  ([#5176](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5176))
- Rename ServerSpanNaming to HttpRouteHolder
  ([#5211](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5211))
- Don't run testLatestDeps on alpha/beta/rc versions
  ([#5258](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5258))
- Refactor HTTP attributes extractors to use composition over inheritance
  ([#5030](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5030),
  [#5194](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5194)
  [#5267](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5267))
- Refactor AttributesExtractor so that it extracts route from Context
  ([#5288](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5288))
- Publish gradle-plugins to Maven Central
  ([#5333](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5333))

## Version 1.10.1 (2022-01-27)

### 🛠️ Bug fixes

- Regression in project reactor context propagation instrumentation
  ([#5188](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5188))
- Recover from duplicate class definition errors
  ([#5185](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5185))
- StringIndexOutOfBoundsException in AWS SDK v1 when using request object subclass
  ([#5231](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5231))
- Update to OTel SDK 1.10.1
  ([#5218](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5218))

## Version 1.10.0 (2022-01-15)

### Migration notes

- The `opentelemetry-log4j-2.13.2` artifact has been renamed
  to `opentelemetry-context-data-2.16-autoconfigure`
- The `opentelemetry-logback-1.0` artifact has been renamed to `opentelemetry-logback-mdc-1.0`
- The `opentelemetry-ratpack-1.4` artifact has been renamed to `opentelemetry-ratpack-1.7`
  and only supports Ratpack 1.7 and above now

### 🌟 New javaagent instrumentation

- Logback appender instrumentation to send logs through the OpenTelemetry logging pipeline
  ([#4939](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4939),
  [#4968](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4968))
- Log4j 2.x appender instrumentation to send logs through the OpenTelemetry logging pipeline
  ([#4944](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4944),
  [#4959](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4959),
  [#4966](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4966))
- Log4j 1.2 appender instrumentation to send logs through the OpenTelemetry logging pipeline
  ([#4943](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4943))
- java.util.logging instrumentation to send logs through the OpenTelemetry logging pipeline
  ([#4941](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4941))
- Micrometer instrumentation to send micrometer metrics through the OpenTelemetry metrics pipeline
  ([#4919](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4919),
  [#5001](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5001),
  [#5017](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5017))

### 🌟 New library instrumentation

- Logback appender to send logs through the OpenTelemetry logging pipeline
  ([#4984](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4984))
- Log4j 2.x appender to send logs through the OpenTelemetry logging pipeline
  ([#4375](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4375),
  [#4907](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4907))
- Ktor instrumentation
  ([#4983](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4983))
- Micrometer instrumentation to send micrometer metrics through the OpenTelemetry metrics pipeline
  ([#5063](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5063))

### 📈 Enhancements

- Renamed Apache Dubbo and Log4j MDC library artifacts
  ([#4779](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4779))
- Added http4 handler to camel instrumentation
  ([#4650](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4650))
- Capture servlet request parameters
  ([#4703](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4703))
- Propagate Context instead of SpanContext in Kafka instrumentation
  ([#4806](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4806))
- Instrument ContextPropagationOperator to bridge lib/agent calls
  ([#4786](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4786))
- Add shouldStart() call to Armeria server instrumentation
  ([#4843](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4843))
- Capture RPC metrics
  ([#4838](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4838))
- Update log4j library base version
  ([#4914](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4914))
- Rename log4j-thread-context modules to log4j-context-data
  ([#4957](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4957))
- Support latest oshi version
  ([#4993](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4993))
- Support latest RxJava version
  ([#4954](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4954))
- Create producer span from spring integration instrumentation
  ([#4932](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4932))
- Capture servlet request parameters at the end of the request
  ([#5019](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5019))
- Don't extract deprecated cassandra keyspace attribute
  ([#5041](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5041))
- Add OTLP logs exporters
  ([#5060](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5060),
  [#5088](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5088))
- End redisson span when the operation actually ends
  ([#5073](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5073))
- Don't capture high-cardinality http.target as metrics attribute
  ([#5081](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5081))

### 🛠️ Bug fixes

- Remove virtual field interfaces from reflection results
  ([#4722](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4722))
- Work around jvm crash on early 1.8
  ([#4345](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4345))
- Fix http.url handing in vert.x 3 http client
  ([#4739](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4739))
- Capture missing RMI spans
  ([#4764](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4764))
- Avoid crashing on early 1.8 openjdk vms
  ([#4789](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4789))
- Fix Quarkus correlation
  ([#4883](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4883))
- Fix RabbitMQ instrumentation consumption on empty headers
  ([#4903](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4903))
- Fix NPE in Apache HttpClient 4.0 instrumentation
  ([#4913](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4913))
- Fix NPE in RocketMQ instrumentation
  ([#4901](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4901))
- Fix time units in HTTP & RPC metrics
  ([#4963](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4963))
- Fix some gauge types
  ([#4962](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4962))
- Fix context propagation for undertow async dispatch
  ([#4950](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4950))
- Fix redefinition failure on openj9
  ([#5009](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5009))
- Fix NPE in rmi server instrumentation
  ([#5042](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/5042))

### 🧰 Tooling

- Merge start and end time extractors
  ([#4692](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4692))
- Move cache implementations to internal package
  ([#4746](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4746))
- Reorganize shared servlet code (intro
  to [#4317](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4317))
  ([#4785](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4785))
- Move `AppServerBridge` and `MappingResolver` to `servlet-common:bootstrap`
  ([#4817](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4817))
- Move `ServletContextPath` to `servlet-common:bootstrap`
  ([#4824](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4824))
- Expose AutoConfiguredOpenTelemetrySdk to AgentListener
  ([#4831](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4831))
- Deprecate the Tracer API
  ([#4868](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4868))
- Remove ConfigPropertiesAdapter as it's no longer needed
  ([#4888](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4888))
- Refactor `ServerSpanNaming` (in preparation for `http.route`)
  ([#4852](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4852))
- Move SpanKey to internal package
  ([#4869](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4869))

## Version 1.9.2 (2022-01-07)

### 🛠️ Bug fixes

- Fix reactor-netty memory/connection leak
  ([#4867](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4867))

## Version 1.9.1 (2021-12-01)

### 🛠️ Bug fixes

- Shade class references within AWS SDK service files
  ([#4752](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4752))

## Version 1.9.0 (2021-11-25)

### 📈 Enhancements

- Don't report 400 level as error for SERVER spans
  ([#4403](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4403))
- Netty instrumentation now captures `http.scheme`
  ([#4446](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4446),
  [#4576](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4576))
- Stabilize HTTP headers capturing configuration property names
  ([#4459](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4459))
- Add metrics to remaining http instrumentation
  ([#4541](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4541))
- Remove hibernate session spans
  ([#4538](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4538))
- Support Jedis 4
  ([#4555](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4555))
- Trace DNS resolution in Netty 4.1 and reactor-netty
  ([#4587](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4587),
  [#4627](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4627))
- Update garbage collector instruments to be async counters
  ([#4600](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4600))
- Update HTTP metrics view to match the specification
  ([#4556](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4556))
- Improve Spring Integration interceptor ordering
  ([#4602](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4602))
- Support Restlet 2.0
  ([#4535](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4535))
- Improved capture of couchbase queries
  ([#4615](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4615))
- Trace SSL handshakes in netty 4.0 and 4.1
  ([#4635](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4635),
  [#4604](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4604))
- Capture exception on finatra controller spans
  ([#4669](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4669))
- Capture exception on async servlet spans
  ([#4677](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4677))
- Automatic AWS library instrumentor
  ([#4607](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4607))
- Support spring boot 2.6.0
  ([#4687](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4687))

### 🛠️ Bug fixes

- Preserve caught netty exception in the context instead of calling end()
  ([#4413](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4413))
- Extract net attributes both on start and on end in netty HTTP client
  ([#4420](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4420))
- Capture metric dimensions from end attributes also
  ([#4430](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4430))
- Avoid logging servlet3 muzzle failure when running on servlet2
  ([#4474](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4474))
- Fix JettyHttpClient9TracingInterceptor NullPointerException
  ([#4527](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4527))
- Fix context propagation in tomcat thread pool
  ([#4521](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4521))
- Add missing java.util.logging.Logger methods to PatchLogger
  ([#4540](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4540))
- Fix ClassCircularityError when running with security manager
  ([#4557](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4557))
- Fix sun.misc.Unsafe generation on Java 17
  ([#4558](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4558))
- Fix IndexOutOfBounds in apache http clients
  ([#4575](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4575))
- Fix RMI instrumentation on Java 17
  ([#4577](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4577))
- Fix Spring Integration instrumentation name
  ([#4601](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4601))
- Capture instrumentation version provided by application tracer correctly when using agent
  ([#4630](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4630))
- Ensure that netty 4.0 instrumentation is not applied to 4.1
  ([#4626](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4626))
- Fix muzzle problems happening when netty without SSL is used
  ([#4631](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4631))
- Fix memory leak when using ktor-client-java
  ([#4637](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4637))
- Fix quartz instrumentation name
  ([#4657](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4657))
- Fix Spring Integration context leak
  ([#4673](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4673))
- Fix exemplars
  ([#4678](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4678))
- Fix and enforce Android support
  ([#4671](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4671),
  [#4667](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4667)
  [#4505](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4505))

### 🧰 Tooling

- Migrate to Spock 2
  ([#4458](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4458))
- Rename `newBuilder()` to `builder()`
  ([#4475](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4475))
- Sync gradle-plugins version with main project
  ([#4248](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4248))
- Muzzle match only once in each class loader
  ([#4543](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4543))
- Inject helper resources only once
  ([#4573](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4573))
- Improve muzzle check for constructors
  ([#4591](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4591))
- Add version to the InstrumenterBuilder and Instrumenter
  ([#4611](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4611))
- Add a ClassAndMethod class to Instrumentation API
  ([#4619](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4619))
- Implement a dedicated reactor-netty 1.0 instrumentation
  ([#4662](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4662))
- Remove gRPC dependency for export
  ([#4674](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4674))
- Start using Gradle Enterprise instance
  ([#4663](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4663))

## Version 1.8.0 - Bad Release

Due to an issue in the publishing infrastructure, a bad release was published as 1.8.0. Do not use
it.

## Version 1.7.0 (2021-10-19)

### 📈 Enhancements

- Change the default javaagent artifact to have exporters, introduce new `-slim` artifact,
  and deprecate the `-all` artifact
  ([#4106](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4106))
- Support jlinked images without jdk.unsupported module
  ([#4154](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4154))
  ([#4124](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4124))
- Added experimental option to suppress messaging receive spans
  ([#4187](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4187))
  ([#4204](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4204))
- Refine 404 handling in Restlet instrumentation
  ([#4206](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4206))
- Remove dynamo db.name attribute
  ([#4208](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4208))
- Remove capturing http.url in server instrumentation in favor of http.scheme, http.host
  and http.target
  ([#4209](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4209))
- Intern db info to reduce memory consumption
  ([#4263](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4263))
- Better JAX-RS async cancel handling
  ([#4279](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4279))
- Extract HTTP request/response headers as span attributes
  ([#4237](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4237),
  [#4309](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4309),
  [#4320](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4320),
  [#4321](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4321),
  [#4328](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4328),
  [#4395](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4395))
- Support kafka streams 3
  ([#4236](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4236))
- AWS lambda - improvements in custom type handling in wrappers, SQS event wrapper added
  ([#4254](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4254))
- Add code attributes to quartz spans
  ([#4332](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4332))
- Collect more attributes from servlet instrumenter
  ([#4356](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4356))
- Allow reactor instrumentation to pick up spans from reactor context
  ([#4159](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4159))
- Hide virtual field accessor interface methods from reflection
  ([#4390](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4390))

### 🛠️ Bug fixes

- Fix spring context reload issue
  ([#4051](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4051))
- Remove incorrect lettuce db.statement attribute
  ([#4160](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4160))
- Fix tomcat async spans
  ([#4339](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4339))

### 🧰 Tooling

- Add start/end time to RequestListener
  ([#4155](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4155))
- Add context customizer hook to Instrumenter API
  ([#4167](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4167))
- Transform lambda classes
  ([#4182](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4182))
- Separate HTTP client/server AttributesExtractors
  ([#4195](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4195))
- Introduce muzzle-specific interface to InstrumentationModule
  ([#4207](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4207))
- Make it possible to use InstrumentationContext (now VirtualField) from library instrumentation
  ([#4218](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4218))
- Add functionality to generate API changes
  ([#4285](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4285))
- Split NetAttributesExtractor into NetClientAttributesExtractor and NetServerAttributesExtractor
  ([#4287](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4287))
- Back VirtualField with a volatile field
  ([#4355](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4355))
- Convert AttributesExtractor to interface
  ([#4363](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4363))
- Rename some `*InstrumenterBuilder` classes to `*InstrumenterFactory`
  ([#4391](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4391))
- rename `newBuilder()` to `builder()`
  ([#4407](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4407))

## Version 1.6.2 (2021-09-30)

### 🛠️ Bug fixes

- The 1.6.1 patch release was not backwards compatible with javaagent extensions built against 1.6.0
  ([#4245](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4245))

## Version 1.6.1 (2021-09-29)

### 🛠️ Bug fixes

- Fix possible JDBC instrumentation deadlock
  ([#4191](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4191))

## Version 1.6.0 (2021-09-18)

### 🌟 New javaagent instrumentation

- Add instrumentation for Quartz 2.0
  ([#4017](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4017))
- Restlet instrumentation
  ([#3946](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3946))

### 🌟 New library instrumentation

- Add instrumentation for Quartz 2.0
  ([#4017](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4017))
- Restlet instrumentation
  ([#3946](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3946))

### 📈 Enhancements

- Extract Jedis 3 net attributes from InetSocketAddress
  ([#3912](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3912))
- Add option to suppress controller and view spans
  ([#3865](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3865))
- Capture http.user_agent for AsyncHttpClient
  ([#3930](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3930))
- Instrument spring-kafka batch message listeners
  ([#3922](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3922))
- Use unsafe to inject classes to the bootstrap class loader
  ([#4026](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4026))
- Some performance optimizations
  ([#4004](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4004),
  [#4006](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4006),
  [#4008](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4008),
  [#4013](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4013),
  [#4014](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4014))
- Do not fallback to net attributes for http.client_ip
  ([#4063](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4063))
- Start a CONSUMER span for Kafka poll()
  ([#4041](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4041))
- Support otlp http exporter
  ([#4068](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4068))
- Better grpc events
  ([#4098](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4098))

### 🛠️ Bug fixes

- Bridge span keys defined in instrumentation-api
  ([#3911](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3911))
- Hide generated fields and methods from reflection
  ([#3948](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3948))
- Remove invalid message header
  ([#3958](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3958))
- Fix memleak in the Netty ChannelPipeline instrumentation
  ([#4053](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4053))
- Fix grpc instrumentation of callbacks
  ([#4097](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4097))
- Bridge trace builder
  ([#4090](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4090))
- Remove original handler when removelast in netty
  ([#4123](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4123))

### 🧰 Tooling

- Deprecate old extensions
  ([#3825](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3825))
- Add request parameter to EndTimeExtractor
  ([#3947](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3947))
- Make Config behave exactly as SDK DefaultConfigProperties
  ([#4035](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4035))
- Fix extension shading
  ([#4064](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4064))
- Add error parameter to EndTimeExtractor and AttributesExtractor#onEnd()
  ([#3988](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3988))
- Allow adding multiple ContextStore fields to one key class
  ([#4067](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4067),
  [#4084](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4084),
  [#4110](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4110))

## Version 1.5.3 (2021-08-31)

### 🛠️ Bug fixes

- Fix parsing of unclean map values in Config
  ([#4032](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/4032))

## Version 1.5.2 (2021-08-27)

### 🛠️ Bug fixes

- Fix unbounded metrics cardinality, which in particular causes memory leak when not using any
  metrics exporter
  ([#3972](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3972))

## Version 1.5.1 (2021-08-25)

### 🛠️ Bug fixes

- Fix broken Android level 21-25 support in OkHttp 3 library instrumentation
  ([#3910](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3910))
- Fix maven central pom file for the opentelemetry-javaagent artifact
  ([#3929](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3929))
- Fix maven central pom file for the opentelemetry-agent-for-testing artifact
  ([#3935](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3935))

## Version 1.5.0 (2021-08-22)

### 🌟 New library instrumentation

- Library instrumentation for Apache HTTP Client 4.3
  ([#3623](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3623))
- Library instrumentation for Ratpack server
  ([#3749](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3749))

### 📈 Enhancements

- Support Couchbase 3.2.0
  ([#3645](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3645))
- Handle port and IPv6 in forwarded headers
  ([#3651](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3651))
- Set real Hibernate span name on method entry to help samplers
  ([#3603](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3603))
- Reduce overhead of unsampled requests
  ([#3681](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3681))
- Sanitize SQL in Apache Camel instrumentation
  ([#3683](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3683),
  [#3717](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3717))
- Add option to create span on new netty connection
  ([#3707](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3707))
- Propagate context into jdk http client callback
  ([#3719](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3719))
- Instrument Tomcat executor to support async servlets in new Tomcat 9.0.52 release
  ([#3789](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3789))
- Add otlp-logging exporter
  ([#3807](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3807))
- Add new option to support capturing nested client spans of different types
  ([#3691](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3691))
- Propagate context to lettuce callbacks
  ([#3839](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3839))
- Instrument ForkJoinTask.fork()
  ([#3849](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3849))
- Implement a Call.Factory for okhttp 3.x+ library instrumentation
  ([#3812](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3812))
- Record exception in Dubbo instrumentation
  ([#3851](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3851))
- Propagate context to elasticsearch callbacks
  ([#3858](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3858),
  [#3861](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3861))
- Added Vertx http client 4 instrumentation
  ([#3665](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3665))
- Make empty agent bridged context equal root context
  ([#3869](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3869))

### 🛠️ Bug fixes

- Fix OkHttp 3 correlation when using callback under concurrency
  ([#3669](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3669),
  [#3676](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3676))
- Fix Netty span not captured on read timeout
  ([#3613](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3613))
- Fix Netty connection failure handling when listener is lambda
  ([#3569](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3569))
- Fix NullPointerException in Apache HttpAsyncClient instrumentation
  ([#3692](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3692))
- Fix NullPointerException in Tomcat instrumentation
  ([#3705](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3705))
- Fix Apache HttpClient telemetry when host and absolute URI are used
  ([#3694](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3694))
- Fix JDK http client should propagate even when sampled out
  ([#3736](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3736))
- Limit netty exception capture to netty spans
  ([#3809](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3809))
- Fix jetty httpclient returning empty response when instrumented
  ([#3831](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3831),
  [#3833](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3833))
- Don't clobber user decorators in Armeria client instrumentation
  ([#3873](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3873))
- Use valid Java identifiers for message keys
  ([#3863](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3863))
- Fix ClassNotFoundException: HandlerMappingResourceNameFilter in some ear deployments
  ([#3718](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3718))

### 🧰 Tooling

- Improve extension sample documentation and add it to the README file
  ([#3656](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3656))
- Extract muzzle check plugin
  ([#3657](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3657))
- Move instrumentation specific classes out of javaagent-instrumentation-api
  ([#3604](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3604))
- Publish muzzle plugins to Gradle Plugin Portal
  ([#3720](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3720),
  [#3763](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3763))
- Fill `http.client_ip` in ServerInstrumenter
  ([#3756](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3756))
- Fix printMuzzleReferences gradle task
  ([#3808](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3808))
- Introduce stable property for external extensions
  ([#3823](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3823))
- Run tests on j9 JVM during CI
  ([#3764](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3764))
- Support looking up a ContextStore from outside of Advice
  ([#3827](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3827))
- Deprecate MetricExporterFactory
  ([#3862](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3862))
- Don't pass configuration to SDK autoconfigure through system props
  ([#3866](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3866))
- Rename Config get\*Property() methods to get\*()
  ([#3881](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3881))

## Version 1.4.0 (2021-07-20)

### ☢️ Behavioral changes

- Updated all instrumentation names to `io.opentelemetry.{libName}-{libVersion}`
  ([#3411](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3411))
- Updated RabbitMQ to follow semantic conventions
  ([#3425](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3425))

### 🌟 New javaagent instrumentation

- Jetty 9 HTTP client instrumentation
  ([#3079](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3079))

### 🌟 New library instrumentation

- Jetty 9 HTTP client instrumentation
  ([#3079](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3079))
- Jdbc instrumentation
  ([#3367](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3367))

### 📈 Enhancements

- Make @RabbitListener propagate context properly
  ([#3339](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3339))
- Add peer.service to grpc javaagent instrumentation
  ([#3357](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3357))
- Propagate context to cassandra4 callbacks
  ([#3371](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3371))
- Update Armeria instrumentation to support new Armeria 1.9.0 release
  ([#3407](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3407))
- Context propagation for ratpack Execution.fork()
  ([#3416](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3416))

### 🛠️ Bug fixes

- Fix Kafka stream instrumentation to support Kafka 2.6 and above
  ([#3438](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3438))
- Fix Dubbo trace/span cross-process propagation
  ([#3442](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3442))
- Fix `peer.service` configuration mapping
  ([#3378](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3378))

### 🧰 Tooling

- Hide Config#create() method and use builder everywhere
  ([#3338](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3338))
- Ignore task classes using IgnoredTypesConfigurer
  ([#3380](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3380))
- Exclude duplicate classes from final jars
  ([#3432](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3432),
  [#3430](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3430))
- Port AsyncSpanEndStrategy to Instrumenter API
  ([#3262](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3262))
- Rename `opentelemetry-javaagent-api` artifact to `opentelemetry-javaagent-instrumentation-api`
  ([#3513](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3513))

## Version 1.3.1 (2021-06-23)

### 🛠️ Bug fixes

- Fix incorrect dependency in published BOM
  ([#3376](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3376))
- Fix UnsupportedOperationException with reactor-rabbitmq
  ([#3381](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3381))
- Fix Spring JMS not being instrumented
  ([#3359](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3359))

## Version 1.3.0 (2021-06-17)

### ☢️ Behavioral changes

- Update agent logger prefix
  ([#3007](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3007))
- Remove khttp instrumentation
  ([#3087](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3087))
- Enable akka actor instrumentation by default
  ([#3173](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3173))

### 🌟 New javaagent instrumentation

- Spring Integration javaagent instrumentation
  ([#3295](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3295))

### 🌟 New library instrumentation

- Spring Integration library instrumentation
  ([#3120](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3120))

### 📈 Enhancements

- Support peer-service-mapping in OkHttp3 instrumentation
  ([#3063](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3063))
- Low cardinality span names for Hibernate spans
  ([#3106](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3106))
- Propagate context to armeria callbacks
  ([#3108](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3108))
- Add attributes to netty connection failure span
  ([#3115](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3115))
- Defer initialization of OpenTelemetry in spring-boot-autoconfigure
  ([#3171](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3171))
- Support couchbase 3.1.6
  ([#3194](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3194))
- New experimental support for agent extensions
  ([#2881](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2881),
  [#3071](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3071),
  [#3226](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3226),
  [#3237](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3237))
- Propagate context to akka http callbacks
  ([#3263](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3263))

### 🛠️ Bug fixes

- Remove Netty instrumented handler wrapper when original handler is removed
  ([#3026](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3026))
- Fix memory leak when Netty handler is a lambda
  ([#3059](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3059))
- Fix race condition on Undertow
  ([#2992](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2992))
- Remove db.connection_string from redis instrumentation
  ([#3094](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3094))
- Fix context propagation leak in Akka instrumentation
  ([#3099](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3099))
- Fix webflux handler span sporadically not ending
  ([#3150](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3150))
- End span on cancellation of subscription to reactive publishers
  ([#3153](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3153))
- End span on cancellation of Guava future
  ([#3175](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3175))
- Create Netty connection failure span only when first operation fails
  ([#3228](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3228))
- Internal instrumentation should always be enabled by default
  ([#3257](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3257))
- Fix context propagation leak in Akka HTTP instrumentation
  ([#3264](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3264))
- Only include exporters in the `-all` jar
  ([#3286](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3286))
- Fix ForkJoinPool sometimes not instrumented
  ([#3293](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3293))

### 🧰 Tooling

- Migrate MuzzlePlugin to Java
  ([#2996](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2996),
  [#3017](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3017))
- Refactor TypeInstrumentation#transformers() method
  ([#3019](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3019))
- Change a couple of Longs to Integers in Instrumenter API
  ([#3043](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3043))
- Add peer.service to Instrumenter API
  ([#3050](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3050))
- Add response type parameter to db attributes extractor
  ([#3093](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3093))
- Add optimized Attributes implementation for Instrumenter
  ([#3136](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3136))
- Rename ComponentInstaller to AgentListener and add #order() method
  ([#3182](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3182))
- Update ByteBuddy
  ([#3254](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3254))
- Introduce IgnoredTypesConfigurer SPI to enable defining per-module ignores
  ([#3219](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3219))
- Extract agent shadow configuration to conventions script
  ([#3256](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3256))
- Deprecate SpanExporterFactory in favor of ConfigurableSpanExporterProvider
  ([#3299](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3299))
- Refactor span names class
  ([#3281](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3281))
- Move http client/server testing dependencies to internal package
  ([#3305](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/3305))

## Version 1.2.0 (2021-05-14)

### ☢️ Behavioral changes

- AWS lambda flush timeout raised to 10 seconds
  ([#2855](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2855))
- `SERVER` span names improved for Spring MVC, Grails, Wicket, and Struts
  ([#2814](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2814))
- `SERVER` span names improved for Servlet filters
  ([#2887](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2887))
- `SERVER` span names improved for Resteasy
  ([#2900](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2900))
- `SERVER` span names improved for Jersey and CXF
  ([#2919](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2919))
- JAX-RS `@ApplicationPath` annotation captured as part of `SERVER` span name
  ([#2824](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2824))
- RequestDispatcher `forward()` and `include()` internal spans removed
  ([#2816](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2816))
- Raised gRPC min version supported to 1.6 in order to use new gRPC context bridge API
  ([#2948](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2948))

### 🌟 New javaagent instrumentation

- RxJava 3
  ([#2794](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2794))

### 🌟 New library instrumentation

- RxJava 3
  ([#2794](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2794))

### 📈 Enhancements

- Support sub-millisecond precision for start/end times on Java 9+
  ([#2600](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2600))
- `@WithSpan` async support added for methods returning async Reactor 3.x types
  ([#2714](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2714))
- `@WithSpan` async support added for methods returning Guava ListenableFuture
  ([#2811](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2811))
- Semantic attributes `code.namespace` and `code.function` captured on JAX-RS internal spans
  ([#2805](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2805))
- Context propagated to reactor-netty callbacks
  ([#2850](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2850))

### 🛠️ Bug fixes

- gRPC context bridging issues
  ([#2564](https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/2564),
  [#2959](https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/2959))
- URL credentials of the form `https://username:password@www.example.com/` no longer captured
  ([#2707](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2707))
- Spring MVC instrumentation can cause Spring MVC to misroute requests under some conditions
  ([#2815](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2815))
- RxJava2 NoSuchFieldError
  ([#2836](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2836))
- Duplicate http client tracing headers
  ([#2842](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2842))
- Netty 4.1 listeners could not be removed by application
  ([#2851](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2851))
- NPE caused in gRPC ProtoReflectionService
  ([#2876](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2876))
- Context leak when using Ratpack
  ([#2910](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2910))
- Context leak when using Jetty
  ([#2920](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2920))
- Servlet instrumentation overwrites setStatus that was set manually earlier
  ([#2929](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2929))
- Spans not captured on interface default methods annotated with JAX-RS annotations
  ([#2930](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2930))

### 🧰 Tooling

- Documented how to write InstrumentationModule line by line
  ([#2793](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2793))
- New instrumenter API used in JMS instrumentation
  ([#2803](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2803))
- Instrumenter API improvements
  ([#2860](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2860))
- Muzzle checks whether used fields are actually declared somewhere
  ([#2870](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2870))
- Extracted javaagent-extension-api from tooling & spi
  ([#2879](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2879))
  - You no longer have to depend on the `javaagent-tooling` module to implement custom
    instrumentations: a new `javaagent-extension-api` module was introduced, containing all the
    necessary instrumentation classes and interfaces;
  - `InstrumentationModule` and `TypeInstrumentation` were moved to
    the `io.opentelemetry.javaagent.extension.instrumentation` package;
  - `AgentElementMatchers`, `ClassLoaderMatcher` and `NameMatchers` were moved to
    the `io.opentelemetry.javaagent.extension.matcher` package;
  - A new SPI `AgentExtension` was introduced: it replaces `ByteBuddyAgentCustomizer`;
  - `InstrumentationModule#getOrder()` was renamed to `order()`;
  - `InstrumentationModule#additionalHelperClassNames()` has been removed;
    use `isHelperClass(String)` instead if you use the muzzle compile plugin. If you're not using
    muzzle, you can override `getMuzzleHelperClassNames()` directly instead;
  - `InstrumentationModule#getAllHelperClassNames()` has been removed; you can
    call `getMuzzleHelperClassNames()` to retrieve all helper class names instead.

## Version 1.1.0 (2021-04-14)

### ☢️ Behavioral changes

- Update servlet attribute names for log injection, from `traceId` and `spanId` to `trace_id` and
  `span_id`
  ([#2593](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2593))
- Renamed `runtime.jvm.gc.collection` metric to `runtime.jvm.gc.time`
  ([#2616](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2616))

### 🌟 New javaagent instrumentation

- Elasticsearch 7
  ([#2514](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2514),
  [#2528](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2528))
- Couchbase 3.1
  ([#2524](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2524))
- Grails
  ([#2512](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2512))
- RocketMQ
  ([#2263](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2263))
- Lettuce 6
  ([#2589](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2589))
- Servlet 5
  ([#2609](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2609))
- Vaadin web framework
  ([#2619](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2619))
- GWT
  ([#2652](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2652))
- Tapestry web framework
  ([#2690](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2690))
- `@WithSpan` support for methods returning CompletableFuture
  ([#2530](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2530))
- `@WithSpan` support for methods returning async RxJava 2 types
  ([#2530](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2530))

### 🌟 New library instrumentation

- Library instrumentation for AWS SDK v1
  ([#2525](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2525))
- Library instrumentation for Lettuce 5.1
  ([#2533](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2533))
- RocketMQ
  ([#2263](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2263))
- Lettuce 6
  ([#2589](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2589))
- Spring Boot Autoconfigure support for `@WithSpan` methods returning CompletableFuture
  ([#2618](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2618))
- Spring Boot Autoconfigure support for `@WithSpan` methods returning async RxJava 2 types
  ([#2530](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2530))

### 📈 Improvements

- Move attributes to span builder for use by samplers
  ([#2587](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2587))
- Apache Camel - SNS propagation
  ([#2562](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2562))
- Apache Camel - S3 to SQS propagation
  ([#2583](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2583))
- Added `runtime.jvm.gc.count` metric
  ([#2616](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2616))
- Support reactor netty `HttpClient.from` construction
  ([#2650](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2650))
- Improve akka instrumentation
  ([#2737](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2737))
- Record internal metric for SQL cache misses
  ([#2747](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2747))
- End Netty 4.1 client and server spans when the response has completed, instead of when the
  response has started
  ([#2641](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2641))

### 🛠️ Bug fixes

- Fix RestTemplateInterceptor so that it calls endExceptionally() on exception
  ([#2516](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2516))
- Fix app failure under Eclipse OSGi
  ([#2521](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2521))
- Fix undertow span ending too early
  ([#2560](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2560))
- Fix context leak in AWS SDK 2.2 and RocketMQ instrumentations
  ([#2637](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2637))
- Fix hang when a webflux http request is made inside of another webflux http request
  (e.g. auth filter)
  ([#2646](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2646))
- Fix `@WithSpan` instrumentation breaking Java 6 classes
  ([#2699](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2699))
- Fix context not propagated over JMS when explicit destination used
  ([#2702](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2702))
- Fix StackOverflowError if jdbc driver implementation of Connection getMetaData calls Statement
  execute
  ([#2756](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2756))

### 🧰 Tooling

- Make muzzle reference creation package(s) configurable
  ([#2615](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2615))
- Instrumentations now can skip defining context store manually
  ([#2775](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2775))
- New Instrumenter API
  ([#2596](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/2596))
