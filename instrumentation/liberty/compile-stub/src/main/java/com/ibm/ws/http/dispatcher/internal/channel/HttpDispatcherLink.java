/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.ibm.ws.http.dispatcher.internal.channel;

import com.ibm.wsspi.http.HttpResponse;

// https://github.com/OpenLiberty/open-liberty/blob/gm-20.0.0.1/dev/com.ibm.ws.transport.http/src/com/ibm/ws/http/dispatcher/internal/channel/HttpDispatcherLink.java
@SuppressWarnings("OtelInternalJavadoc")
public class HttpDispatcherLink {

  public HttpResponse getResponse() {
    throw new UnsupportedOperationException();
  }
}
