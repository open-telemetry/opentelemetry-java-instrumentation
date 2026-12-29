/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.httpurlconnection;

final class HttpUrlResponse {
  final int statusCode;
  final boolean headersAvailable;

  HttpUrlResponse(int statusCode, boolean headersAvailable) {
    this.statusCode = statusCode;
    this.headersAvailable = headersAvailable;
  }
}
