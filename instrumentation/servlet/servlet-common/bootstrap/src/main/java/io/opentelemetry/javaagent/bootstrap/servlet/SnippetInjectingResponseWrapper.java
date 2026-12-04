/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.servlet;

import java.io.OutputStream;

public interface SnippetInjectingResponseWrapper {

  boolean isContentTypeTextHtml();

  boolean isCurrentBinding(OutputStream stream, InjectionState state);

  boolean updateContentLengthIfPreviouslySet();

  boolean isNotSafeToInject();

  String getCharacterEncoding();
}
