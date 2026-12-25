/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.common.v1_8;

import com.ning.http.client.AsyncHandler;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import java.util.concurrent.atomic.AtomicReference;

public class VirtualFieldHelper {
  public static final VirtualField<AsyncHandler<?>, AtomicReference<AsyncHandlerData>>
      ASYNC_HANDLER_DATA =
          VirtualField.find(
              AsyncHandler.class, AtomicReference.class, "asyncHttpClientHandlerData");

  private VirtualFieldHelper() {}
}
