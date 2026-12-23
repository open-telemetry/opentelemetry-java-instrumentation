/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.opensearch.v3_0;

import io.opentelemetry.instrumentation.api.incubator.semconv.db.DbClientAttributesGetter;
import io.opentelemetry.instrumentation.api.incubator.semconv.net.internal.ServerTarget;
import io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues;
import java.util.concurrent.CompletionException;
import javax.annotation.Nullable;
import org.opensearch.client.opensearch._types.OpenSearchException;
import org.opensearch.client.opensearch.core.BulkResponse;
import org.opensearch.client.opensearch.core.bulk.BulkResponseItem;

final class OpenSearchAttributesGetter
    implements DbClientAttributesGetter<OpenSearchRequest, Object> {

  @Override
  public String getDbSystemName(OpenSearchRequest request) {
    return DbSystemNameIncubatingValues.OPENSEARCH;
  }

  @Override
  @Nullable
  public String getDbNamespace(OpenSearchRequest request) {
    return null;
  }

  @Override
  @Nullable
  public String getDbQueryText(OpenSearchRequest request) {
    return request.getBody();
  }

  @Override
  @Nullable
  public String getDbOperationName(OpenSearchRequest request) {
    return request.getMethod();
  }

  @Override
  @Nullable
  public String getErrorType(
      OpenSearchRequest request, @Nullable Object response, @Nullable Throwable error) {
    Integer statusCode = getStatusCode(error);
    if (statusCode != null && (statusCode >= 400 || statusCode < 100)) {
      return statusCode.toString();
    }
    if (error != null) {
      return error.getClass().getName();
    }
    if (response instanceof BulkResponse && ((BulkResponse) response).errors()) {
      for (BulkResponseItem item : ((BulkResponse) response).items()) {
        if (item.error() != null && item.status() >= 400 && item.status() < 600) {
          return Integer.toString(item.status());
        }
      }
      return "_OTHER";
    }
    return null;
  }

  @Override
  @Nullable
  public String getDbResponseStatusCode(
      OpenSearchRequest request, @Nullable Object response, @Nullable Throwable error) {
    Integer statusCode = getStatusCode(error);
    return statusCode != null ? statusCode.toString() : null;
  }

  @Override
  @Nullable
  public String getServerAddress(OpenSearchRequest request) {
    ServerTarget target = request.getServerTarget();
    return target != null ? target.getAddress() : null;
  }

  @Override
  @Nullable
  public Integer getServerPort(OpenSearchRequest request) {
    ServerTarget target = request.getServerTarget();
    return target != null ? target.getPort() : null;
  }

  @Nullable
  private static Integer getStatusCode(@Nullable Throwable error) {
    if (error instanceof CompletionException) {
      error = error.getCause();
    }
    return error instanceof OpenSearchException ? ((OpenSearchException) error).status() : null;
  }
}
