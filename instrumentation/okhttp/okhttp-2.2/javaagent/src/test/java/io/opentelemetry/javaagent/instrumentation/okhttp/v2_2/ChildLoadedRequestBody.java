/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.okhttp.v2_2;

import com.squareup.okhttp.MediaType;
import com.squareup.okhttp.RequestBody;
import io.opentelemetry.context.Context;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;
import okio.BufferedSink;

public class ChildLoadedRequestBody extends RequestBody {
  private final AtomicReference<Context> bodyContext;

  public ChildLoadedRequestBody(AtomicReference<Context> bodyContext) {
    this.bodyContext = bodyContext;
  }

  @Override
  public MediaType contentType() {
    return MediaType.parse("text/plain");
  }

  @Override
  public void writeTo(BufferedSink sink) throws IOException {
    bodyContext.set(Context.current());
    sink.writeUtf8("request body");
  }
}
