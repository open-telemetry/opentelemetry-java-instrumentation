/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.micrometer.v1_5;

interface RemovableMeter {

  void onRemove();

  static void close(AutoCloseable instrument) {
    close(instrument, false);
  }

  static void close(AutoCloseable instrument, boolean wrapRuntimeExceptions) {
    try {
      instrument.close();
    } catch (RuntimeException e) {
      if (!wrapRuntimeExceptions) {
        throw e;
      }
      throw new IllegalStateException("SDK instruments should never throw on close()", e);
    } catch (Exception e) {
      throw new IllegalStateException("SDK instruments should never throw on close()", e);
    }
  }
}
