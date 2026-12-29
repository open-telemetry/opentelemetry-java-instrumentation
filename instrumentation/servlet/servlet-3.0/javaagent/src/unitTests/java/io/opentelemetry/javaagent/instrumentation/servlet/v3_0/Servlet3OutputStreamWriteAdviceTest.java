/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v3_0;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

import io.opentelemetry.javaagent.instrumentation.servlet.v3_0.snippet.ServletOutputStreamInjectionState;
import java.io.IOException;
import javax.servlet.ServletOutputStream;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

class Servlet3OutputStreamWriteAdviceTest {

  private static final byte[] BYTES = new byte[] {'a', 'b', 'c'};

  @Test
  void writeBytesFailsOpenWhenInjectionStateLookupFails() throws Exception {
    ServletOutputStream stream = new TestOutputStream();
    try (MockedStatic<ServletOutputStreamInjectionState> mocked =
        mockStatic(ServletOutputStreamInjectionState.class)) {
      mocked
          .when(() -> ServletOutputStreamInjectionState.getInjectionState(any()))
          .thenThrow(new NoClassDefFoundError("test"));

      assertThat(Servlet3OutputStreamWriteBytesAdvice.methodEnter(stream, BYTES)).isTrue();
    }
  }

  @Test
  void writeBytesAndOffsetFailsOpenWhenInjectionStateLookupFails() throws Exception {
    ServletOutputStream stream = new TestOutputStream();
    try (MockedStatic<ServletOutputStreamInjectionState> mocked =
        mockStatic(ServletOutputStreamInjectionState.class)) {
      mocked
          .when(() -> ServletOutputStreamInjectionState.getInjectionState(any()))
          .thenThrow(new NoClassDefFoundError("test"));

      assertThat(Servlet3OutputStreamWriteBytesAndOffsetAdvice.methodEnter(stream, BYTES, 0, 3))
          .isTrue();
    }
  }

  @Test
  void writeIntFailsOpenWhenInjectionStateLookupFails() throws Exception {
    ServletOutputStream stream = new TestOutputStream();
    try (MockedStatic<ServletOutputStreamInjectionState> mocked =
        mockStatic(ServletOutputStreamInjectionState.class)) {
      mocked
          .when(() -> ServletOutputStreamInjectionState.getInjectionState(any()))
          .thenThrow(new NoClassDefFoundError("test"));

      assertThat(Servlet3OutputStreamWriteIntAdvice.methodEnter(stream, 'a')).isTrue();
    }
  }

  private static class TestOutputStream extends ServletOutputStream {

    @Override
    public void write(int b) throws IOException {}
  }
}
