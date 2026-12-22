/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.mongo.v3_1;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.DbAttributes.DB_NAMESPACE;
import static io.opentelemetry.semconv.DbAttributes.DB_OPERATION_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import com.mongodb.ServerAddress;
import com.mongodb.connection.ClusterId;
import com.mongodb.connection.ConnectionDescription;
import com.mongodb.connection.ServerId;
import com.mongodb.event.CommandListener;
import com.mongodb.event.CommandStartedEvent;
import com.mongodb.event.CommandSucceededEvent;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class MongoBulkWriteTest {

  @RegisterExtension
  private static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @ParameterizedTest
  @MethodSource("commandReplies")
  void reportsBulkWriteOutcome(
      String command, String reply, @Nullable String errorType, @Nullable String responseCode) {
    CommandListener listener =
        MongoTelemetry.create(testing.getOpenTelemetry()).createCommandListener();
    ConnectionDescription connection =
        new ConnectionDescription(new ServerId(new ClusterId(), new ServerAddress()));

    listener.commandStarted(
        new CommandStartedEvent(
            1, connection, "admin", command, new BsonDocument(command, new BsonInt32(1))));
    listener.commandSucceeded(
        new CommandSucceededEvent(1, connection, command, BsonDocument.parse(reply), 1));

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasStatus(errorType == null ? StatusData.unset() : StatusData.error())
                .hasAttributesSatisfyingExactly(
                    equalTo(DB_SYSTEM_NAME, "mongodb"),
                    equalTo(DB_NAMESPACE, "admin"),
                    equalTo(DB_OPERATION_NAME, command),
                    equalTo(ERROR_TYPE, errorType),
                    equalTo(DB_RESPONSE_STATUS_CODE, responseCode))));
    testing.waitAndAssertMetrics(
        "io.opentelemetry.mongo-3.1",
        metric ->
            metric
                .hasName("db.client.operation.duration")
                .hasHistogramPointsSatisfying(point ->
                    point.hasAttributesSatisfying(
                        equalTo(DB_OPERATION_NAME, command),
                        equalTo(ERROR_TYPE, errorType),
                        equalTo(DB_RESPONSE_STATUS_CODE, responseCode))));
  }

  private static Stream<Arguments> commandReplies() {
    return Stream.of(
        argumentSet(
            "partial success uses the first usable code from a failed write",
            "bulkWrite",
            "{\"ok\": 1, \"nErrors\": 3, \"nInserted\": 1, \"cursor\": {\"firstBatch\": [{\"ok\":"
                + " 1, \"idx\": 0, \"n\": 1}, {\"ok\": 0, \"idx\": 1, \"code\": 0}, {\"ok\": 0.0,"
                + " \"idx\": 2, \"code\": 11000}, {\"ok\": 0, \"idx\": 3, \"code\": 121}]}}",
            "11000",
            "11000"),
        argumentSet(
            "errors not present in the first batch have no response code",
            "bulkWrite",
            "{\"ok\": 1, \"nErrors\": 1, \"cursor\": {\"id\": 42, \"firstBatch\": []}}",
            "_OTHER",
            null),
        argumentSet(
            "write concern error supplies the code when no write error is available",
            "bulkWrite",
            "{\"ok\": 1, \"nErrors\": 1, \"cursor\": {\"firstBatch\": []}, \"writeConcernError\":"
                + " {\"code\": 64}}",
            "64",
            "64"),
        argumentSet(
            "verbose successful writes do not report an error",
            "bulkWrite",
            "{\"ok\": 1, \"nErrors\": 0, \"cursor\": {\"firstBatch\": [{\"ok\": 1, \"idx\": 0,"
                + " \"n\": 1}]}}",
            null,
            null),
        argumentSet(
            "a successful getMore can return failed writes without failing itself",
            "getMore",
            "{\"ok\": 1, \"cursor\": {\"nextBatch\": [{\"ok\": 0, \"idx\": 1, \"code\": 11000}]}}",
            null,
            null));
  }
}
