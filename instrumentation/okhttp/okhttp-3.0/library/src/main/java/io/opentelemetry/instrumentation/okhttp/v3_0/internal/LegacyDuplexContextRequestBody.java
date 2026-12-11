/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.okhttp.v3_0.internal;

import io.opentelemetry.context.Context;
import okhttp3.RequestBody;
import okhttp3.internal.duplex.DuplexRequestBody;

final class LegacyDuplexContextRequestBody extends ContextRequestBody implements DuplexRequestBody {

  static RequestBody wrap(RequestBody delegate, Context context) {
    return new LegacyDuplexContextRequestBody(delegate, context);
  }

  LegacyDuplexContextRequestBody(RequestBody delegate, Context context) {
    super(delegate, context);
  }
}
