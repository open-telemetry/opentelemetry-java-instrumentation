/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.logback.appender.v1_0;

import static io.opentelemetry.api.common.AttributeKey.booleanKey;
import static io.opentelemetry.api.common.AttributeKey.doubleKey;
import static io.opentelemetry.api.common.AttributeKey.longKey;
import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;

import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import java.util.HashMap;
import java.util.Map;
import net.logstash.logback.argument.StructuredArguments;
import net.logstash.logback.marker.MapEntriesAppendingMarker;
import net.logstash.logback.marker.ObjectAppendingMarker;
import net.logstash.logback.marker.RawJsonAppendingMarker;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

class LogstashStructuredArgsTest {
  private static final Logger logger = LoggerFactory.getLogger("TestLogger");

  @RegisterExtension
  private static final LibraryInstrumentationExtension testing =
      LibraryInstrumentationExtension.create();

  @BeforeAll
  static void setupAll() {
    OpenTelemetryAppender.install(testing.getOpenTelemetry());
  }

  @Test
  void basicStructuredArgumentWithV() {
    logger.info("Basic structured arg: {}", StructuredArguments.v("customer_id", "123"));

    testing.waitAndAssertLogRecords(logRecord ->
        logRecord
            .hasBody("Basic structured arg: 123")
            .hasAttributesSatisfyingExactly(equalTo(stringKey("customer_id"), "123")));
  }

  @Test
  void structuredArgumentWithKeyValue() {
    logger.info("Processing order: {}", StructuredArguments.keyValue("order_id", "ORD-456"));

    testing.waitAndAssertLogRecords(logRecord ->
        logRecord
            .hasBody("Processing order: order_id=ORD-456")
            .hasAttributesSatisfyingExactly(equalTo(stringKey("order_id"), "ORD-456")));
  }

  @Test
  void multipleStructuredArguments() {
    logger.info(
        "Transaction: {} amount: {}",
        StructuredArguments.v("customer_id", "789"),
        StructuredArguments.v("amount", 99.99));

    testing.waitAndAssertLogRecords(logRecord ->
        logRecord
            .hasBody("Transaction: 789 amount: 99.99")
            .hasAttributesSatisfyingExactly(
                equalTo(stringKey("customer_id"), "789"), equalTo(doubleKey("amount"), 99.99)));
  }

  @Test
  void otelEventNameInStructuredArgument() {
    logger.info(
        "Event occurred: {}",
        StructuredArguments.keyValue("key1", "val1"),
        StructuredArguments.keyValue("otel.event.name", "MyEventName"));

    testing.waitAndAssertLogRecords(logRecord ->
        logRecord
            .hasBody("Event occurred: key1=val1")
            .hasEventName("MyEventName")
            .hasAttributesSatisfyingExactly(equalTo(stringKey("key1"), "val1")));
  }

  @Test
  void structuredArgumentsWithTypedValues() {
    long timestamp = System.currentTimeMillis();
    logger.info(
        "User logged in: {} at {} with session: {}",
        StructuredArguments.v("user_id", 12345),
        StructuredArguments.v("timestamp", timestamp),
        StructuredArguments.v("session_active", true));

    testing.waitAndAssertLogRecords(logRecord ->
        logRecord.hasAttributesSatisfyingExactly(
            equalTo(longKey("user_id"), 12345L),
            equalTo(longKey("timestamp"), timestamp),
            equalTo(booleanKey("session_active"), true)));
  }

  @Test
  void logWithStructuredArgument() {
    Map<String, Object> eventData = new HashMap<>();
    eventData.put("foo", "bar");
    logger.info("message: {}", StructuredArguments.entries(eventData));

    testing.waitAndAssertLogRecords(logRecord ->
        logRecord
            .hasBody("message: {foo=bar}")
            .hasAttributesSatisfyingExactly(equalTo(stringKey("foo"), "bar")));
  }

  @Test
  void structuredArgumentSubclasses() {
    Map<String, Object> entries = new HashMap<>();
    entries.put("map1", 1);
    entries.put("map2", "text");

    logger.info(
        "Subclasses: {} {} {}",
        new CustomObjectAppendingMarker("field1", "value1"),
        new CustomRawJsonAppendingMarker("field2", "{\"k\":\"v\"}"),
        new CustomMapEntriesAppendingMarker(entries));

    testing.waitAndAssertLogRecords(logRecord ->
        logRecord.hasAttributesSatisfyingExactly(
            equalTo(stringKey("field1"), "value1"),
            equalTo(stringKey("field2"), "{\"k\":\"v\"}"),
            equalTo(longKey("map1"), 1L),
            equalTo(stringKey("map2"), "text")));
  }

  private static final class CustomObjectAppendingMarker extends ObjectAppendingMarker {
    private static final long serialVersionUID = 1L;

    CustomObjectAppendingMarker(String fieldName, Object object) {
      super(fieldName, object);
    }
  }

  private static final class CustomRawJsonAppendingMarker extends RawJsonAppendingMarker {
    private static final long serialVersionUID = 1L;

    CustomRawJsonAppendingMarker(String fieldName, String rawJson) {
      super(fieldName, rawJson);
    }
  }

  private static final class CustomMapEntriesAppendingMarker extends MapEntriesAppendingMarker {
    private static final long serialVersionUID = 1L;

    CustomMapEntriesAppendingMarker(Map<?, ?> map) {
      super(map);
    }
  }
}
