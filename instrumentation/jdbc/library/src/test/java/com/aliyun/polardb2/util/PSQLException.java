/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.aliyun.polardb2.util;

import java.sql.SQLException;
import javax.annotation.Nullable;

/** Test fixture for the exception type thrown by the PolarDB JDBC driver. */
public final class PSQLException extends SQLException {

  public PSQLException(@Nullable String sqlState, int errorCode) {
    super("test", sqlState, errorCode);
  }
}
