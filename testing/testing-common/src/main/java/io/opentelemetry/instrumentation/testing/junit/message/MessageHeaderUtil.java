/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.testing.junit.message;

import io.opentelemetry.api.common.AttributeKey;
import java.util.List;

/**
 * @deprecated Use {@link AttributeKey#stringArrayKey(String)} with the full {@code
 *     messaging.header.<key>} attribute name instead. May be removed in the next minor release.
 */
@Deprecated
public class MessageHeaderUtil {

  /**
   * @deprecated Use {@link AttributeKey#stringArrayKey(String)} with the full {@code
   *     messaging.header.<key>} attribute name instead. May be removed in the next minor release.
   */
  @Deprecated
  public static AttributeKey<List<String>> headerAttributeKey(String headerName) {
    return AttributeKey.stringArrayKey("messaging.header." + headerName);
  }

  private MessageHeaderUtil() {}
}
