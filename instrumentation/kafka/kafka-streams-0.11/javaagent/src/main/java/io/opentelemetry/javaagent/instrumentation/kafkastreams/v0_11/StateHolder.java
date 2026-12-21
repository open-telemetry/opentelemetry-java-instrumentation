/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkastreams.v0_11;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaProcessRequest;
import javax.annotation.Nullable;

public class StateHolder {
  private static final ThreadLocal<StateHolder> currentState = new ThreadLocal<>();

  @Nullable private State state;

  public static ThreadLocal<StateHolder> currentState() {
    return currentState;
  }

  public void closeScope() {
    if (state != null) {
      state.getScope().close();
    }
  }

  @Nullable
  public State getState() {
    return state;
  }

  public void set(KafkaProcessRequest request, Context context, Scope scope) {
    this.state = new State(request, context, scope);
  }

  public static final class State {
    private final KafkaProcessRequest request;
    private final Scope scope;
    private final Context context;

    public State(KafkaProcessRequest request, Context context, Scope scope) {
      this.request = request;
      this.context = context;
      this.scope = scope;
    }

    public Scope getScope() {
      return scope;
    }

    public KafkaProcessRequest getRequest() {
      return request;
    }

    public Context getContext() {
      return context;
    }
  }
}
