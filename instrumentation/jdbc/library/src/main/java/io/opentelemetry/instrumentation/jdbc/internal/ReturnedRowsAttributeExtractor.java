/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal;

import static io.opentelemetry.api.common.AttributeKey.longKey;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import javax.annotation.Nullable;

final class ReturnedRowsAttributeExtractor implements AttributesExtractor<DbRequest, Long> {

  // copied from DbIncubatingAttributes
  private static final AttributeKey<Long> DB_RESPONSE_RETURNED_ROWS =
      longKey("db.response.returned_rows");

  @Override
  public void onStart(AttributesBuilder attributes, Context parentContext, DbRequest request) {}

  @Override
  public void onEnd(
      AttributesBuilder attributes,
      Context context,
      DbRequest request,
      @Nullable Long returnedRows,
      @Nullable Throwable error) {
    attributes.put(DB_RESPONSE_RETURNED_ROWS, returnedRows);
  }
}
