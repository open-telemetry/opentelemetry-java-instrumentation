/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.scala.forkjoin.v2_8;

import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.bootstrap.executors.PropagatedContext;
import scala.concurrent.forkjoin.ForkJoinTask;

public class VirtualFields {

  public static final VirtualField<ForkJoinTask<?>, PropagatedContext>
      FORK_JOIN_TASK_PROPAGATED_CONTEXT =
          VirtualField.find(ForkJoinTask.class, PropagatedContext.class);

  private VirtualFields() {}
}
