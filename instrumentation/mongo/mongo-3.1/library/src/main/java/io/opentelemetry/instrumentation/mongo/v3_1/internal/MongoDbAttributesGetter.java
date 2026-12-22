/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.mongo.v3_1.internal;

import static io.opentelemetry.instrumentation.api.internal.StringUtils.truncate;
import static java.util.Arrays.asList;

import com.mongodb.MongoException;
import com.mongodb.connection.ConnectionDescription;
import com.mongodb.event.CommandStartedEvent;
import com.mongodb.event.CommandSucceededEvent;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.DbClientAttributesGetter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.SocketAddress;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.annotation.Nullable;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonValue;
import org.bson.codecs.BsonDocumentCodec;
import org.bson.codecs.EncoderContext;
import org.bson.json.JsonWriter;
import org.bson.json.JsonWriterSettings;

class MongoDbAttributesGetter
    implements DbClientAttributesGetter<CommandStartedEvent, CommandSucceededEvent> {

  // copied from DbIncubatingAttributes.DbSystemNameIncubatingValues
  private static final String MONGODB = "mongodb";

  private static final String BULK_WRITE = "bulkWrite";
  private static final String HIDDEN_CHAR = "?";
  private static final Set<String> COMMANDS_WITH_COLLECTION_NAME_AS_VALUE =
      new HashSet<>(
          asList(
              "aggregate",
              "count",
              "distinct",
              "mapReduce",
              "geoSearch",
              "delete",
              "find",
              "killCursors",
              "findAndModify",
              "insert",
              "update",
              "create",
              "drop",
              "createIndexes",
              "listIndexes"));

  @Nullable private static final Method IS_TRUNCATED_METHOD;

  static {
    IS_TRUNCATED_METHOD =
        Arrays.stream(JsonWriter.class.getMethods())
            .filter(method -> method.getName().equals("isTruncated"))
            .findFirst()
            .orElse(null);
  }

  private final boolean captureQueryText;
  private final boolean querySanitizationEnabled;
  private final int maxNormalizedQueryLength;
  @Nullable private final MongoConnectionPeerResolver connectionPeerResolver;
  @Nullable private final JsonWriterSettings jsonWriterSettings;

  // only used by tests
  MongoDbAttributesGetter(boolean querySanitizationEnabled, int maxNormalizedQueryLength) {
    this(true, querySanitizationEnabled, maxNormalizedQueryLength, null);
  }

  MongoDbAttributesGetter(
      boolean captureQueryText,
      boolean querySanitizationEnabled,
      int maxNormalizedQueryLength,
      @Nullable MongoConnectionPeerResolver connectionPeerResolver) {
    this.captureQueryText = captureQueryText;
    this.querySanitizationEnabled = querySanitizationEnabled;
    this.maxNormalizedQueryLength = maxNormalizedQueryLength;
    this.connectionPeerResolver = connectionPeerResolver;
    this.jsonWriterSettings = createJsonWriterSettings(maxNormalizedQueryLength);
  }

  @Override
  public String getDbSystemName(CommandStartedEvent event) {
    return MONGODB;
  }

  @Override
  @Nullable
  public String getDbNamespace(CommandStartedEvent event) {
    return event.getDatabaseName();
  }

  @Override
  @Nullable
  public String getDbCollectionName(CommandStartedEvent event) {
    if (event.getCommandName().equals("getMore")) {
      BsonValue collectionValue = event.getCommand().get("collection");
      if (collectionValue != null) {
        if (collectionValue.isString()) {
          return collectionValue.asString().getValue();
        }
      }
    } else if (COMMANDS_WITH_COLLECTION_NAME_AS_VALUE.contains(event.getCommandName())) {
      BsonValue commandValue = event.getCommand().get(event.getCommandName());
      if (commandValue != null && commandValue.isString()) {
        return commandValue.asString().getValue();
      }
    }
    return null;
  }

  @Override
  @Nullable
  public String getDbQueryText(CommandStartedEvent event) {
    return captureQueryText ? sanitizeQuery(event.getCommand()) : null;
  }

  @Override
  @Nullable
  public String getDbOperationName(CommandStartedEvent event) {
    return event.getCommandName();
  }

  @Nullable
  @Override
  public String getServerAddress(CommandStartedEvent event) {
    MongoServerTarget target = MongoClusterTargets.get(event);
    return target == null ? null : target.getAddress();
  }

  @Nullable
  @Override
  public Integer getServerPort(CommandStartedEvent event) {
    MongoServerTarget target = MongoClusterTargets.get(event);
    return target == null ? null : target.getPort();
  }

  @Nullable
  @Override
  public String getNetworkPeerAddress(
      CommandStartedEvent event, @Nullable CommandSucceededEvent response) {
    MongoNetworkPeer peer = getNetworkPeer(event);
    return peer == null ? null : peer.getAddress();
  }

  @Nullable
  @Override
  public Integer getNetworkPeerPort(
      CommandStartedEvent event, @Nullable CommandSucceededEvent response) {
    MongoNetworkPeer peer = getNetworkPeer(event);
    return peer == null ? null : peer.getPort();
  }

  @Nullable
  @Override
  public SocketAddress getNetworkPeerSocketAddress(
      CommandStartedEvent event, @Nullable CommandSucceededEvent unused) {
    MongoNetworkPeer peer = getNetworkPeer(event);
    return peer == null ? null : peer.getSocketAddress();
  }

  @Nullable
  private MongoNetworkPeer getNetworkPeer(CommandStartedEvent event) {
    ConnectionDescription connectionDescription = event.getConnectionDescription();
    if (connectionDescription == null || connectionPeerResolver == null) {
      return null;
    }
    return connectionPeerResolver.resolve(connectionDescription);
  }

  @Nullable
  @Override
  public String getErrorType(
      CommandStartedEvent request,
      @Nullable CommandSucceededEvent response,
      @Nullable Throwable error) {
    String errorCode = getServerErrorCode(response, error);
    if (errorCode != null) {
      return errorCode;
    }
    if (error != null) {
      return error.getClass().getName();
    }
    if (response != null && BULK_WRITE.equals(response.getCommandName())) {
      BsonDocument document = response.getResponse();
      if (hasBulkWriteErrors(document) || document.isDocument("writeConcernError")) {
        return "_OTHER";
      }
    }
    return null;
  }

  @Nullable
  @Override
  public String getDbResponseStatusCode(
      CommandStartedEvent request,
      @Nullable CommandSucceededEvent response,
      @Nullable Throwable error) {
    Integer writeErrorCode =
        response != null && BULK_WRITE.equals(response.getCommandName())
            ? getServerWriteErrorCode(response)
            : getWriteErrorCode(response);
    if (writeErrorCode != null) {
      return writeErrorCode.toString();
    }
    if (error instanceof MongoException) {
      return Integer.toString(((MongoException) error).getCode());
    }
    return null;
  }

  @Nullable
  private static String getServerErrorCode(
      @Nullable CommandSucceededEvent response, @Nullable Throwable error) {
    Integer writeErrorCode = getServerWriteErrorCode(response);
    if (writeErrorCode != null) {
      return writeErrorCode.toString();
    }
    if (error instanceof MongoException) {
      // MongoException.getCode() only returns a real server error code (a positive value) when the
      // exception came from a server command error. For client-side exceptions the driver uses
      // negative sentinels (e.g. -2, -3, -4), which are meaningless as an error.type.
      int code = ((MongoException) error).getCode();
      if (code > 0) {
        return Integer.toString(code);
      }
    }
    return null;
  }

  @Nullable
  private static Integer getWriteErrorCode(@Nullable CommandSucceededEvent response) {
    if (response == null) {
      return null;
    }
    BsonDocument document = response.getResponse();
    BsonValue writeErrors = document.get("writeErrors");
    if (writeErrors != null && writeErrors.isArray()) {
      for (BsonValue writeError : writeErrors.asArray()) {
        Integer code = errorCode(writeError);
        if (code != null) {
          return code;
        }
      }
    }
    return errorCode(document.get("writeConcernError"));
  }

  @Nullable
  private static Integer getServerWriteErrorCode(@Nullable CommandSucceededEvent response) {
    if (response == null) {
      return null;
    }
    BsonDocument document = response.getResponse();
    if (BULK_WRITE.equals(response.getCommandName()) && hasBulkWriteErrors(document)) {
      Integer code = getBulkWriteErrorCode(document);
      if (code != null) {
        return code;
      }
    }
    BsonValue writeErrors = document.get("writeErrors");
    if (writeErrors != null && writeErrors.isArray()) {
      for (BsonValue writeError : writeErrors.asArray()) {
        Integer code = errorCode(writeError);
        if (code != null && code > 0) {
          return code;
        }
      }
    }
    Integer code = errorCode(document.get("writeConcernError"));
    return code != null && code > 0 ? code : null;
  }

  private static boolean hasBulkWriteErrors(BsonDocument document) {
    BsonValue count = document.get("nErrors");
    return count != null && count.isInt32() && count.asInt32().getValue() > 0;
  }

  @Nullable
  private static Integer getBulkWriteErrorCode(BsonDocument document) {
    // nErrors counts failures across all cursor batches, but only firstBatch belongs to this reply.
    BsonValue cursor = document.get("cursor");
    if (cursor == null || !cursor.isDocument()) {
      return null;
    }
    BsonValue firstBatch = cursor.asDocument().get("firstBatch");
    if (firstBatch == null || !firstBatch.isArray()) {
      return null;
    }
    for (BsonValue entry : firstBatch.asArray()) {
      if (!entry.isDocument()) {
        continue;
      }
      BsonValue ok = entry.asDocument().get("ok");
      if (ok != null && ok.isNumber() && ok.asNumber().doubleValue() == 0) {
        Integer code = errorCode(entry);
        if (code != null && code > 0) {
          return code;
        }
      }
    }
    return null;
  }

  @Nullable
  private static Integer errorCode(@Nullable BsonValue error) {
    if (error == null || !error.isDocument()) {
      return null;
    }
    BsonValue code = error.asDocument().get("code");
    if (code == null || !(code.isInt32() || code.isInt64())) {
      return null;
    }
    long value = code.asNumber().longValue();
    return value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE ? (int) value : null;
  }

  // visible for testing
  String sanitizeQuery(BsonDocument command) {
    StringBuilderWriter stringWriter = new StringBuilderWriter(128);
    // jsonWriterSettings is generally not null but could be due to security manager or unknown
    // API incompatibilities, which we can't detect by Muzzle because we use reflection.
    JsonWriter jsonWriter =
        jsonWriterSettings != null
            ? new JsonWriter(stringWriter, jsonWriterSettings)
            : new JsonWriter(stringWriter);

    if (querySanitizationEnabled) {
      writeScrubbed(command, jsonWriter, /* isRoot= */ true);
    } else {
      new BsonDocumentCodec().encode(jsonWriter, command, EncoderContext.builder().build());
    }

    // If using MongoDB driver >= 3.7, truncation will generally be a no-op due to use of
    // JsonWriterSettings.Builder.maxLength in the static initializer for JSON_WRITER_SETTINGS
    StringBuilder buffer = stringWriter.getBuilder();
    truncate(buffer, maxNormalizedQueryLength);
    return buffer.toString();
  }

  @Nullable
  private static JsonWriterSettings createJsonWriterSettings(int maxNormalizedQueryLength) {
    JsonWriterSettings settings = null;
    try {
      // The static JsonWriterSettings.builder() method was introduced in the 3.5 release
      Optional<Method> buildMethod =
          Arrays.stream(JsonWriterSettings.class.getMethods())
              .filter(method -> method.getName().equals("builder"))
              .findFirst();
      if (buildMethod.isPresent()) {
        Class<?> builderClass = buildMethod.get().getReturnType();
        Object builder = buildMethod.get().invoke(null, (Object[]) null);

        // The JsonWriterSettings.Builder.indent method was introduced in the 3.5 release,
        // but checking anyway
        Optional<Method> indentMethod =
            Arrays.stream(builderClass.getMethods())
                .filter(method -> method.getName().equals("indent"))
                .findFirst();
        if (indentMethod.isPresent()) {
          indentMethod.get().invoke(builder, false);
        }

        // The JsonWriterSettings.Builder.maxLength method was introduced in the 3.7 release
        Optional<Method> maxLengthMethod =
            Arrays.stream(builderClass.getMethods())
                .filter(method -> method.getName().equals("maxLength"))
                .findFirst();
        if (maxLengthMethod.isPresent()) {
          // Keep one extra code unit so truncation can detect a surrogate pair across the boundary.
          int writerMaxLength =
              maxNormalizedQueryLength == Integer.MAX_VALUE
                  ? maxNormalizedQueryLength
                  : maxNormalizedQueryLength + 1;
          maxLengthMethod.get().invoke(builder, writerMaxLength);
        }
        settings =
            (JsonWriterSettings)
                builderClass.getMethod("build", (Class<?>[]) null).invoke(builder, (Object[]) null);
      }
    } catch (IllegalAccessException | InvocationTargetException | NoSuchMethodException ignored) {
      // Ignore
    }
    if (settings == null) {
      try {
        // Constructor removed in 4.0+ so use reflection. 4.0+ will have used the builder above.
        settings = JsonWriterSettings.class.getConstructor(Boolean.TYPE).newInstance(false);
      } catch (InstantiationException
          | IllegalAccessException
          | InvocationTargetException
          | NoSuchMethodException ignored) {
        // Ignore
      }
    }

    return settings;
  }

  private static boolean writeScrubbed(BsonDocument origin, JsonWriter writer, boolean isRoot) {
    writer.writeStartDocument();
    boolean firstField = true;
    for (Map.Entry<String, BsonValue> entry : origin.entrySet()) {
      writer.writeName(entry.getKey());
      // the first field of the root document is the command name, so we preserve its value
      // (which for most CRUD commands is the collection name)
      if (isRoot && firstField && entry.getValue().isString()) {
        writer.writeString(entry.getValue().asString().getValue());
      } else {
        if (writeScrubbed(entry.getValue(), writer)) {
          return true;
        }
      }
      firstField = false;
    }
    writer.writeEndDocument();
    return false;
  }

  private static boolean writeScrubbed(BsonArray origin, JsonWriter writer) {
    writer.writeStartArray();
    for (BsonValue value : origin) {
      if (writeScrubbed(value, writer)) {
        return true;
      }
    }
    writer.writeEndArray();
    return false;
  }

  private static boolean writeScrubbed(BsonValue origin, JsonWriter writer) {
    if (origin.isDocument()) {
      return writeScrubbed(origin.asDocument(), writer, /* isRoot= */ false);
    } else if (origin.isArray()) {
      return writeScrubbed(origin.asArray(), writer);
    } else {
      writer.writeString(HIDDEN_CHAR);
      return isTruncated(writer);
    }
  }

  private static boolean isTruncated(JsonWriter writer) {
    if (IS_TRUNCATED_METHOD == null) {
      return false;
    } else {
      try {
        return (boolean) IS_TRUNCATED_METHOD.invoke(writer, (Object[]) null);
      } catch (IllegalAccessException | InvocationTargetException ignored) {
        return false;
      }
    }
  }
}
