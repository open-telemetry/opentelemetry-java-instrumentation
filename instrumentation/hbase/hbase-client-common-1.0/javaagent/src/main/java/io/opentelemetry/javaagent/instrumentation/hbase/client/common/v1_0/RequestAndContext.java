/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0;

import com.google.auto.value.AutoValue;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0.HbaseClientState.RpcScope;
import javax.annotation.Nullable;

@AutoValue
public abstract class RequestAndContext implements RpcScope {

  public static RequestAndContext create(HbaseRequest request, Scope scope, Context context) {
    return new AutoValue_RequestAndContext(request, scope, context);
  }

  public abstract HbaseRequest getRequest();

  public abstract Scope getScope();

  public abstract Context getContext();

  @Override
  @Nullable
  public final RequestAndContext restore() {
    return HbaseClientState.replaceRequestAndContext(this);
  }
}
