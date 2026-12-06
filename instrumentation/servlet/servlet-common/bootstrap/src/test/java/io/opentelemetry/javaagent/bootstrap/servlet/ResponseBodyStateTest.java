/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.servlet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

class ResponseBodyStateTest {
  @Test
  void unknownLengthSurvivesDiscardsAndStopsBothOutputModes() {
    ResponseBodyState body = new ResponseBodyState(ignored -> true);
    SnippetInjectingResponseWrapper wrapper = mock(SnippetInjectingResponseWrapper.class);
    when(wrapper.isContentTypeTextHtml()).thenReturn(true);

    body.suspendInjection();
    body.discardBody(false, false, false);
    assertThat(new InjectionState(wrapper, body, false).shouldProcessWrite()).isTrue();

    body.markLengthUncertain();
    body.discardBody(true, true, true);
    assertThat(new InjectionState(wrapper, body, true).shouldProcessWrite()).isFalse();
    assertThat(new InjectionState(wrapper, body, false).shouldProcessWrite()).isFalse();

    SnippetResponseBody.Dispatch dispatch = SnippetResponseBody.beginDispatch(body, true);
    try {
      SnippetResponseBody.observeForward(body);
    } finally {
      SnippetResponseBody.endDispatch(dispatch);
    }
    assertThat(new InjectionState(wrapper, body, true).shouldProcessWrite()).isFalse();
    assertThat(new InjectionState(wrapper, body, false).shouldProcessWrite()).isFalse();
  }
}
