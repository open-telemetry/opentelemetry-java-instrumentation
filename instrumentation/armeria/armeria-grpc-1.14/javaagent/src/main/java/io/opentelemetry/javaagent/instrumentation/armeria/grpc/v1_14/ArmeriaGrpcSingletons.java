/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.armeria.grpc.v1_14;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.instrumentation.api.incubator.config.internal.DeclarativeConfigUtil;
import io.opentelemetry.instrumentation.grpc.v1_6.GrpcTelemetry;

public class ArmeriaGrpcSingletons {

  private static final GrpcTelemetry telemetry =
      GrpcTelemetry.builder(GlobalOpenTelemetry.get())
          .setEmitMessageEvents(
              DeclarativeConfigUtil.getInstrumentationConfig(GlobalOpenTelemetry.get(), "grpc")
                  .getBoolean("emit_message_events", false))
          .build();

  public static GrpcTelemetry telemetry() {
    return telemetry;
  }

  private ArmeriaGrpcSingletons() {}
}
