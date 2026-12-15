/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import io.opentelemetry.instrumentation.api.semconv.network.ServerAttributesGetter;
import javax.annotation.Nullable;

final class OpenAiServerAttributesGetter implements ServerAttributesGetter<OpenAiRequest> {

  @Nullable
  @Override
  public String getServerAddress(OpenAiRequest request) {
    return request.getServerAddress().getAddress();
  }

  @Nullable
  @Override
  public Integer getServerPort(OpenAiRequest request) {
    return request.getServerAddress().getPort();
  }
}
