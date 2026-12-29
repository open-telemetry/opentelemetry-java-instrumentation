/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;

import io.opentelemetry.instrumentation.api.incubator.semconv.db.SqlClientAttributesGetter;
import java.util.Collection;
import java.util.List;
import javax.annotation.Nullable;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.SdkRequest;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;

class RdsDataSqlAttributesGetter
    implements SqlClientAttributesGetter<ExecutionAttributes, Response> {

  // copied from DbIncubatingAttributes.DbSystemNameIncubatingValues
  private static final String OTHER_SQL = "other_sql";

  @Override
  public String getDbSystemName(ExecutionAttributes request) {
    // RDS Data requests do not identify whether the engine is Aurora MySQL or PostgreSQL.
    return OTHER_SQL;
  }

  @Override
  @Nullable
  public String getDbNamespace(ExecutionAttributes request) {
    return sdkRequest(request).getValueForField("database", String.class).orElse(null);
  }

  @Override
  public Collection<String> getRawQueryTexts(ExecutionAttributes request) {
    String sql = sdkRequest(request).getValueForField("sql", String.class).orElse(null);
    return sql == null ? emptyList() : singletonList(sql);
  }

  @Override
  public boolean isParameterizedQuery(ExecutionAttributes request, int queryIndex) {
    SdkRequest sdkRequest = sdkRequest(request);
    List<?> parameters = getListField(sdkRequest, "parameters");
    if (!parameters.isEmpty()) {
      return true;
    }
    for (Object parameterSet : getListField(sdkRequest, "parameterSets")) {
      if (parameterSet instanceof Collection && !((Collection<?>) parameterSet).isEmpty()) {
        return true;
      }
    }
    return false;
  }

  @Override
  @Nullable
  public Long getDbOperationBatchSize(ExecutionAttributes request) {
    Object parameterSets =
        sdkRequest(request).getValueForField("parameterSets", Object.class).orElse(null);
    if (parameterSets instanceof List) {
      return (long) ((List<?>) parameterSets).size();
    }
    return null;
  }

  @Override
  @Nullable
  public String getErrorType(
      ExecutionAttributes request, @Nullable Response response, @Nullable Throwable error) {
    if (error instanceof AwsServiceException) {
      AwsErrorDetails details = ((AwsServiceException) error).awsErrorDetails();
      String errorCode = details == null ? null : details.errorCode();
      if (errorCode != null && !errorCode.isEmpty()) {
        return errorCode;
      }
    }
    return error == null ? null : error.getClass().getName();
  }

  private static SdkRequest sdkRequest(ExecutionAttributes request) {
    return request.getAttribute(TracingExecutionInterceptor.SDK_REQUEST_ATTRIBUTE);
  }

  private static List<?> getListField(SdkRequest request, String fieldName) {
    Object value = request.getValueForField(fieldName, Object.class).orElse(null);
    return value instanceof List ? (List<?>) value : emptyList();
  }
}
