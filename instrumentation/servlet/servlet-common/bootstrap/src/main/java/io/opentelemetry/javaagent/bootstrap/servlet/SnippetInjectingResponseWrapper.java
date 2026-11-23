/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.servlet;

import io.opentelemetry.javaagent.bootstrap.servlet.InjectionState.StreamState;
import java.io.OutputStream;

public interface SnippetInjectingResponseWrapper {

  boolean isIncludeRequest();

  boolean isContentTypeTextHtml();

  boolean isCurrentRequest();

  boolean isCurrentBinding(OutputStream stream, StreamState state);

  boolean updateContentLengthIfPreviouslySet();

  void resetContentLengthIfPreviouslyAdjusted();

  boolean isNotSafeToInject();

  String getCharacterEncoding();
}
