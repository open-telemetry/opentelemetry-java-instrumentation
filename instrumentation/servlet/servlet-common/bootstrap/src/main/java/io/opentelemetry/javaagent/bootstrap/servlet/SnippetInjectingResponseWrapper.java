/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.servlet;

import io.opentelemetry.javaagent.bootstrap.servlet.InjectionState.StreamState;
import java.io.OutputStream;

public interface SnippetInjectingResponseWrapper {

  boolean isContentTypeTextHtml();

  boolean isCurrentRequest();

  boolean isCurrentBinding(OutputStream stream, StreamState state);

  default boolean isCurrentIncludeResponse(Object response) {
    return false;
  }

  void updateContentLengthIfPreviouslySet();

  void resetContentLengthIfPreviouslyAdjusted();

  boolean isNotSafeToInject();

  String getCharacterEncoding();
}
