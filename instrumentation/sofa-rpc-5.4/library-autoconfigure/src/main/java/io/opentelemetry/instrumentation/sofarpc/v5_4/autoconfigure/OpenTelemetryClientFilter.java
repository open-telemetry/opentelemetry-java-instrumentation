/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.sofarpc.v5_4.autoconfigure;

import com.alipay.sofa.rpc.config.ConsumerConfig;
import com.alipay.sofa.rpc.core.request.SofaRequest;
import com.alipay.sofa.rpc.core.response.SofaResponse;
import com.alipay.sofa.rpc.ext.Extension;
import com.alipay.sofa.rpc.filter.AutoActive;
import com.alipay.sofa.rpc.filter.Filter;
import com.alipay.sofa.rpc.filter.FilterInvoker;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.instrumentation.sofarpc.v5_4.SofaRpcTelemetry;

@Extension(value = "openTelemetryClient", order = -25000)
@AutoActive(consumerSide = true)
public final class OpenTelemetryClientFilter extends Filter {

  private final Filter delegate;

  public OpenTelemetryClientFilter() {
    delegate = SofaRpcTelemetry.create(GlobalOpenTelemetry.get()).newClientFilter();
  }

  @Override
  public SofaResponse invoke(FilterInvoker invoker, SofaRequest request) {
    return delegate.invoke(invoker, request);
  }

  @Override
  // Suppress rawtypes warning: SOFARPC Filter interface uses raw ConsumerConfig type
  @SuppressWarnings("rawtypes")
  public void onAsyncResponse(
      ConsumerConfig config, SofaRequest request, SofaResponse response, Throwable exception) {
    delegate.onAsyncResponse(config, request, response, exception);
  }
}
