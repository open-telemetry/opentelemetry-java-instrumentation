/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.elasticsearch.transport.common.v5_0;

import io.opentelemetry.instrumentation.api.incubator.semconv.db.DbClientAttributesGetter;
import io.opentelemetry.instrumentation.api.incubator.semconv.net.internal.ServerTarget;
import io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues;
import javax.annotation.Nullable;
import org.elasticsearch.ElasticsearchException;
import org.elasticsearch.action.ActionResponse;
import org.elasticsearch.action.bulk.BulkItemResponse;
import org.elasticsearch.action.bulk.BulkResponse;

public class ElasticsearchTransportAttributesGetter
    implements DbClientAttributesGetter<ElasticTransportRequest, ActionResponse> {

  @Override
  public String getDbSystemName(ElasticTransportRequest request) {
    return DbSystemNameIncubatingValues.ELASTICSEARCH;
  }

  @Override
  @Nullable
  public String getDbNamespace(ElasticTransportRequest request) {
    return null;
  }

  @Override
  @Nullable
  public String getDbQueryText(ElasticTransportRequest request) {
    return null;
  }

  @Override
  @Nullable
  public String getDbOperationName(ElasticTransportRequest request) {
    return ElasticsearchActionNames.wireName(request.getAction());
  }

  @Override
  @Nullable
  public String getErrorType(
      ElasticTransportRequest request,
      @Nullable ActionResponse response,
      @Nullable Throwable error) {
    if (error == null) {
      if (response instanceof BulkResponse) {
        for (BulkItemResponse item : ((BulkResponse) response).getItems()) {
          if (item.isFailed()) {
            return Integer.toString(item.status().getStatus());
          }
        }
      }
      return null;
    }
    if (!(error instanceof ElasticsearchException)) {
      return error.getClass().getName();
    }
    // Elasticsearch wraps the failure that actually occurred, such as IndexNotFoundException, in a
    // generic wrapper such as RemoteTransportException. unwrapCause() peels off the classes that
    // Elasticsearch itself marks as wrappers, leaving the exception that identifies the failure.
    Throwable cause = ((ElasticsearchException) error).unwrapCause();
    return cause.getClass().getName();
  }

  @Override
  @Nullable
  public String getServerAddress(ElasticTransportRequest request) {
    ServerTarget target = request.getServerTarget();
    return target != null ? target.getAddress() : null;
  }

  @Override
  @Nullable
  public Integer getServerPort(ElasticTransportRequest request) {
    ServerTarget target = request.getServerTarget();
    return target != null ? target.getPort() : null;
  }
}
