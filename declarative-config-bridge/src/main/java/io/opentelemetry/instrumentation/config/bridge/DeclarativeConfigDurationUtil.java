/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.config.bridge;

import io.opentelemetry.api.config.DeclarativeConfigProperties;
import java.time.Duration;
import javax.annotation.Nullable;

/**
 * @deprecated Use {@link
 *     io.opentelemetry.instrumentation.declarative.config.bridge.DeclarativeConfigDurationUtil}
 *     instead. May be removed in the next minor release.
 */
@Deprecated
public final class DeclarativeConfigDurationUtil {

  @Nullable
  public static Duration getDuration(DeclarativeConfigProperties properties, String key) {
    return io.opentelemetry.instrumentation.declarative.config.bridge.DeclarativeConfigDurationUtil
        .getDuration(properties, key);
  }

  private DeclarativeConfigDurationUtil() {}
}
