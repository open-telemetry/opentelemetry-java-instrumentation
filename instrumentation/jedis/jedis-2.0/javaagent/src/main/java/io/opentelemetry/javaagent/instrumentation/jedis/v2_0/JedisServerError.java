/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v2_0;

import io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.RedisErrorPrefix;
import javax.annotation.Nullable;
import redis.clients.jedis.exceptions.JedisDataException;

public final class JedisServerError {
  @Nullable
  public static String errorType(@Nullable Throwable error) {
    // Preserve exception-class classification for dedicated Jedis exceptions.
    return error != null && error.getClass() == JedisDataException.class
        ? responseStatusCode(error)
        : null;
  }

  @Nullable
  static String responseStatusCode(@Nullable Throwable confirmedServerError) {
    // Jedis's byte-by-byte decoding can corrupt non-ASCII server-error prefixes.
    return confirmedServerError instanceof JedisDataException
        ? RedisErrorPrefix.extractAscii(confirmedServerError.getMessage())
        : null;
  }

  private JedisServerError() {}
}
