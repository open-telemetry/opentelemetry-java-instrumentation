/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0.snippet;

import static java.nio.charset.StandardCharsets.UTF_16LE;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.bootstrap.servlet.InjectionState;
import io.opentelemetry.javaagent.bootstrap.servlet.InjectionState.StreamState;
import io.opentelemetry.javaagent.bootstrap.servlet.StreamStates;
import io.opentelemetry.javaagent.instrumentation.servlet.common.snippet.OutputStreamSnippetInjectionHelper;
import io.opentelemetry.javaagent.instrumentation.servlet.v5_0.Servlet5ResponseResetAdvice;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class InjectionStateLifetimeTest {
  private static final VirtualField<ServletOutputStream, WeakReference<StreamState>>
      INJECTION_STATE = VirtualField.find(ServletOutputStream.class, WeakReference.class);
  private static final String SNIPPET = "<script>console.log(hi)</script>";
  private static final String HTML = "<head><title>complete</title></head><body>complete</body>";
  private static final String INJECTED =
      "<head>" + SNIPPET + "<title>complete</title></head><body>complete</body>";

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void recycledStreamDoesNotAffectNextRequestWriter(boolean fixedLength) throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper first = fixture.wrap();
    first.setContentType("text/plain");
    first.setContentLength(5);
    first.getOutputStream().write("Hello".getBytes(UTF_8));
    StreamState oldState = ServletOutputStreamInjectionState.getInjectionState(fixture.stream);

    fixture.recycle();
    Servlet5SnippetInjectingResponseWrapper second = fixture.wrap();
    second.setContentType("text/html");
    if (fixedLength) {
      second.setContentLength(HTML.length());
    }
    second.getWriter().write(HTML);
    second.getWriter().flush();

    assertThat(oldState.isCurrentBinding(fixture.stream)).isFalse();
    assertThat(oldState.getBodyState().shouldProcessWrite()).isFalse();
    assertThat(ServletOutputStreamInjectionState.getInjectionState(fixture.stream)).isNull();
    assertThat(fixture.content()).isEqualTo(INJECTED);
    assertThat(fixture.content()).containsOnlyOnce(SNIPPET);
    assertThat(fixture.contentLength).isEqualTo(fixedLength ? INJECTED.length() : -1);
  }

  @Test
  void recycledStreamDoesNotReusePreviousRequestMatchOrContentLength() throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper first = fixture.wrap();
    first.setContentType("text/html");
    first.setContentLength(5);
    first.getOutputStream().write("<he".getBytes(UTF_8));
    StreamState oldState = ServletOutputStreamInjectionState.getInjectionState(fixture.stream);
    assertThat(oldState.getHeadTagBytesSeen()).isEqualTo(3);

    fixture.recycle();
    Servlet5SnippetInjectingResponseWrapper second = fixture.wrap();
    second.setContentType("text/html");
    second.setContentLength("ad><head>".length());
    assertThat(second.getOutputStream()).isSameAs(fixture.stream);
    fixture.stream.write("ad><head>".getBytes(UTF_8));
    fixture.stream.flush();

    assertThat(oldState.isCurrentBinding(fixture.stream)).isFalse();
    assertThat(fixture.content()).isEqualTo("ad><head>" + SNIPPET);
    assertThat(fixture.content()).containsOnlyOnce(SNIPPET);
    assertThat(fixture.contentLength).isEqualTo("ad><head>".length() + SNIPPET.length());
  }

  @Test
  void repeatedStreamAcquisitionKeepsRequestAndStreamState() throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper wrapper = fixture.wrap();
    ServletOutputStream stream = wrapper.getOutputStream();
    StreamState state = ServletOutputStreamInjectionState.getInjectionState(stream);
    WeakReference<StreamState> reference = INJECTION_STATE.get(stream);

    assertThat(wrapper.getOutputStream()).isSameAs(stream);
    assertThat(ServletOutputStreamInjectionState.getInjectionState(stream)).isSameAs(state);
    assertThat(INJECTION_STATE.get(stream)).isSameAs(reference);
    assertThat(fixture.requestState()).isSameAs(state.getBodyState());
    assertThat(fixture.requestStreamState()).isSameAs(state);
    assertThat(fixture.stateAttributeUpdates).isEqualTo(1);
    assertThat(fixture.streamStateAttributeUpdates).isEqualTo(1);
  }

  @Test
  void streamStateIsRegisteredOnlyAfterSuccessfulStreamAcquisition() throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper wrapper = fixture.wrap();

    InjectionState state = requireNonNull(fixture.requestState());
    assertThat(fixture.stateAttributeUpdates).isEqualTo(1);
    assertThat(fixture.requestStreamState()).isNull();
    assertThat(INJECTION_STATE.get(fixture.stream)).isNull();

    fixture.failOutputStreamAcquisition = true;
    fixture.assertNoStreamStateBeforeOutputAcquisition = true;
    assertThatThrownBy(wrapper::getOutputStream).isInstanceOf(IOException.class);

    assertThat(fixture.requestState()).isSameAs(state);
    assertThat(fixture.stateAttributeUpdates).isEqualTo(1);
    assertThat(fixture.requestStreamState()).isNull();
    assertThat(fixture.streamStateAttributeUpdates).isZero();
    assertThat(INJECTION_STATE.get(fixture.stream)).isNull();

    assertThat(wrapper.getOutputStream()).isSameAs(fixture.stream);
    fixture.assertNoStreamStateBeforeOutputAcquisition = false;
    assertThat(ServletOutputStreamInjectionState.getInjectionState(fixture.stream))
        .isSameAs(fixture.requestStreamState());
    assertThat(fixture.requestStreamState().getBodyState()).isSameAs(state);
    assertThat(fixture.stateAttributeUpdates).isEqualTo(1);
    assertThat(fixture.streamStateAttributeUpdates).isEqualTo(1);
  }

  @Test
  void streamAcquisitionSharesStateAcrossWrappersForSameBody() throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper first = fixture.wrap();
    ServletOutputStream stream = first.getOutputStream();
    WeakReference<StreamState> firstReference = INJECTION_STATE.get(stream);
    StreamState firstState = requireNonNull(fixture.requestStreamState());

    Servlet5SnippetInjectingResponseWrapper second = fixture.wrap();
    assertThat(second.getOutputStream()).isSameAs(stream);
    assertThat(ServletOutputStreamInjectionState.getInjectionState(stream)).isSameAs(firstState);
    assertThat(INJECTION_STATE.get(stream)).isSameAs(firstReference);
    assertThat(fixture.requestState()).isSameAs(first.getInjectionState());
    assertThat(firstState.getBodyState().getWrapper()).isSameAs(second);
    assertThat(fixture.stateAttributeUpdates).isEqualTo(1);
    assertThat(fixture.streamStateAttributeUpdates).isEqualTo(1);
  }

  @Test
  void reusedNativeStreamIsReboundForDifferentBody() throws IOException {
    Fixture fixture = new Fixture();
    ServletOutputStream stream = fixture.wrap().getOutputStream();
    WeakReference<StreamState> firstReference = INJECTION_STATE.get(stream);
    StreamState firstState = requireNonNull(fixture.requestStreamState());

    HttpServletResponse response = mock(HttpServletResponse.class);
    when(response.getOutputStream()).thenReturn(stream);
    Servlet5SnippetInjectingResponseWrapper second =
        new Servlet5SnippetInjectingResponseWrapper(fixture.request, response, SNIPPET);
    assertThat(second.getOutputStream()).isSameAs(stream);
    StreamState secondState = requireNonNull(fixture.requestStreamState());

    assertThat(secondState.getBodyState()).isNotSameAs(firstState.getBodyState());
    assertThat(ServletOutputStreamInjectionState.getInjectionState(stream)).isSameAs(secondState);
    assertThat(INJECTION_STATE.get(stream)).isNotSameAs(firstReference);
    assertThat(fixture.requestStreamState()).isSameAs(secondState);
    assertThat(fixture.requestStreamStates().size()).isEqualTo(1);
    assertThat(fixture.streamStateAttributeUpdates).isEqualTo(1);
    assertThat(firstState.isCurrentBinding(stream)).isFalse();
    INJECTION_STATE.set(stream, firstReference);
    assertThat(ServletOutputStreamInjectionState.getInjectionState(stream)).isNull();
    assertThat(INJECTION_STATE.get(stream)).isNull();
  }

  @Test
  void distinctStreamsRemainOwnedAcrossWrappers() throws IOException {
    Fixture fixture = new Fixture();
    fixture.contentType = "text/html";
    ServletOutputStream firstStream = fixture.wrap().getOutputStream();
    StreamState firstState = fixture.requestStreamState();

    ServletOutputStream secondStream = mock(ServletOutputStream.class);
    HttpServletResponse response = mock(HttpServletResponse.class);
    when(response.getOutputStream()).thenReturn(secondStream);
    Servlet5SnippetInjectingResponseWrapper second =
        new Servlet5SnippetInjectingResponseWrapper(fixture.request, response, SNIPPET);
    assertThat(second.getOutputStream()).isSameAs(secondStream);
    StreamState secondState = ServletOutputStreamInjectionState.getInjectionState(secondStream);

    assertThat(fixture.requestStreamStates().size()).isEqualTo(2);
    assertThat(fixture.requestStreamStates().get(firstStream)).isSameAs(firstState);
    assertThat(fixture.requestStreamStates().get(secondStream)).isSameAs(secondState);
    assertThat(fixture.streamStateAttributeUpdates).isEqualTo(1);
    firstStream.write(HTML.getBytes(UTF_8));
    assertThat(fixture.content()).isEqualTo(INJECTED);
    assertThat(fixture.content()).containsOnlyOnce(SNIPPET);
  }

  @Test
  void writerOnlyDoesNotCreateStreamBindings() throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper wrapper = fixture.wrap();
    wrapper.setContentType("text/html");
    wrapper.getWriter().write(HTML);
    wrapper.getWriter().flush();

    assertThat(fixture.content()).isEqualTo(INJECTED);
    assertThat(fixture.requestStreamState()).isNull();
    assertThat(fixture.streamStateAttributeUpdates).isZero();
  }

  @Test
  void sameWrapperKeepsDistinctStreamMatchersAndBindings() throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper wrapper = fixture.wrap();
    wrapper.setContentType("text/html");
    ServletOutputStream firstStream = wrapper.getOutputStream();
    StreamState firstState = requireNonNull(fixture.requestStreamState());
    ServletOutputStream secondStream = mock(ServletOutputStream.class);
    when(fixture.response.getOutputStream()).thenReturn(secondStream);
    assertThat(wrapper.getOutputStream()).isSameAs(secondStream);
    StreamState secondState =
        requireNonNull(ServletOutputStreamInjectionState.getInjectionState(secondStream));

    assertThat(secondState).isNotSameAs(firstState);
    assertThat(secondState.getBodyState()).isSameAs(firstState.getBodyState());
    assertThat(firstState.isCurrentBinding(firstStream)).isTrue();
    assertThat(secondState.isCurrentBinding(secondStream)).isTrue();
    assertThat(firstState.isCurrentBinding(secondStream)).isFalse();
    firstState.processByte('<');
    firstState.processByte('h');
    firstState.processByte('e');
    assertThat(secondState.processByte('a')).isFalse();
    assertThat(firstState.getHeadTagBytesSeen()).isEqualTo(3);
    assertThat(secondState.getHeadTagBytesSeen()).isZero();
    assertThat(secondState.shouldProcessWrite()).isTrue();
    secondState.processByte('<');
    secondState.processByte('h');
    assertThat(secondState.getHeadTagBytesSeen()).isEqualTo(2);
    assertThat(firstState.getHeadTagBytesSeen()).isEqualTo(3);
    firstState.processByte('a');
    firstState.processByte('d');
    assertThat(firstState.processByte('>')).isTrue();
    assertThat(secondState.getHeadTagBytesSeen()).isEqualTo(2);
    assertThat(secondState.shouldProcessWrite()).isFalse();
  }

  @Test
  void completedInjectionSkipsRequestLifetimeLookup() throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper wrapper = fixture.wrap();
    wrapper.setContentType("text/html");
    ServletOutputStream stream = wrapper.getOutputStream();
    fixture.requestAttributeGets = 0;

    stream.write("<head>".getBytes(UTF_8));
    StreamState state = requireNonNull(fixture.requestStreamState());
    assertThat(state.isHeadTagWritten()).isTrue();
    assertThat(fixture.requestAttributeGets).isEqualTo(1);

    fixture.attributes.clear();
    fixture.requestAttributeGets = 0;

    assertThat(ServletOutputStreamInjectionState.getInjectionState(stream)).isSameAs(state);
    stream.write("tail".getBytes(UTF_8));

    assertThat(fixture.requestAttributeGets).isZero();
    assertThat(fixture.content()).isEqualTo("<head>" + SNIPPET + "tail");
    assertThat(fixture.content()).containsOnlyOnce(SNIPPET);
  }

  @Test
  void unfinishedInjectionStateIsRejectedAfterRequestExpires() throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper wrapper = fixture.wrap();
    wrapper.setContentType("text/html");
    ServletOutputStream stream = wrapper.getOutputStream();
    stream.write("<he".getBytes(UTF_8));

    fixture.attributes.clear();

    assertThat(ServletOutputStreamInjectionState.getInjectionState(stream)).isNull();
    assertThat(INJECTION_STATE.get(stream)).isNull();
  }

  @ParameterizedTest
  @EnumSource(Output.class)
  void redispatchRetainsPartialMatchAndInjectsOnce(Output output) throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper first = fixture.wrap();
    first.setContentType("text/html");
    first.setContentLength(12);
    fixture.write(first, output, "<he");

    Servlet5SnippetInjectingResponseWrapper dispatched = fixture.wrap();
    assertThat(dispatched.getInjectionState()).isSameAs(first.getInjectionState());
    fixture.write(dispatched, output, "ad><head>");
    fixture.write(first, output, "<head>");

    assertThat(fixture.content()).isEqualTo("<head>" + SNIPPET + "<head><head>");
    assertThat(fixture.contentLength).isEqualTo(12 + SNIPPET.length());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void streamStateSurvivesHandlerExitUntilContainerWrites(boolean recycled) throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper wrapper = fixture.wrap();
    wrapper.getOutputStream();
    wrapper.setContentType("text/html");
    if (recycled) {
      fixture.recycle();
      fixture.contentType = "text/html";
    }
    // Async writes and container finalization can use the raw stream without reacquiring it.
    fixture.stream.write(HTML.getBytes(UTF_8));
    assertThat(fixture.content()).isEqualTo(recycled ? HTML : INJECTED);
  }

  @ParameterizedTest
  @EnumSource(Output.class)
  @SuppressWarnings("DirectInvocationOnMock")
  void errorDispatchDoesNotInheritAbandonedContentLength(Output output) throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper first = fixture.wrap();
    first.setContentLength(5);
    first.setContentType("text/plain");
    fixture.write(first, Output.STREAM, "Hello");
    fixture.response.reset();
    when(fixture.request.getDispatcherType()).thenReturn(DispatcherType.ERROR);

    Servlet5SnippetInjectingResponseWrapper error = fixture.wrap();
    assertThat(error.getInjectionState()).isNotSameAs(first.getInjectionState());
    error.setContentType("text/html");
    fixture.write(error, output, HTML);
    assertThat(fixture.content()).isEqualTo(INJECTED);
    assertThat(fixture.contentLength).isEqualTo(-1);
  }

  @ParameterizedTest
  @EnumSource(Output.class)
  void resetDiscardsBodyStateAndAllowsNewOutputSelection(Output output) throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper wrapper = fixture.wrap();
    wrapper.setContentType("text/html");
    wrapper.setContentLength(1000);
    fixture.write(wrapper, output == Output.WRITER ? Output.STREAM : Output.WRITER, "<head>");
    wrapper.reset();
    wrapper.setContentType("text/html");
    fixture.write(wrapper, output, HTML);
    assertThat(fixture.content()).isEqualTo(INJECTED);
    assertThat(fixture.contentLength).isEqualTo(-1);
  }

  @ParameterizedTest
  @EnumSource(Output.class)
  void resetBufferDiscardsPartialMatchAcrossRedispatch(Output output) throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper wrapper = fixture.wrap();
    wrapper.setContentType("text/html");
    fixture.write(wrapper, output, "<he");
    wrapper.resetBuffer();
    fixture.write(fixture.wrap(), output, "ad><head>");
    assertThat(fixture.content()).isEqualTo("ad><head>" + SNIPPET);
  }

  @ParameterizedTest
  @EnumSource(Output.class)
  void resetBufferDoesNotAdjustContentLengthTwice(Output output) throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper wrapper = fixture.wrap();
    wrapper.setContentType("text/html");
    wrapper.setContentLength(HTML.length());
    fixture.write(wrapper, output, HTML);
    assertThat(fixture.contentLength).isEqualTo(INJECTED.length());

    wrapper.resetBuffer();
    assertThat(fixture.contentLength).isEqualTo(HTML.length());
    fixture.write(fixture.wrap(), output, HTML);
    assertThat(fixture.content()).isEqualTo(INJECTED);
    assertThat(fixture.contentLength).isEqualTo(INJECTED.length());
  }

  @ParameterizedTest
  @EnumSource(Output.class)
  void ignoredIncludeLengthSettersPreserveAdjustmentUntilReset(Output output) throws IOException {
    for (String setter :
        new String[] {"header", "addHeader", "intHeader", "addIntHeader", "length", "long"}) {
      Fixture fixture = new Fixture();
      Servlet5SnippetInjectingResponseWrapper wrapper = fixture.wrap();
      wrapper.setContentType("text/html");
      wrapper.setContentLength(HTML.length());
      fixture.write(wrapper, output, HTML);
      InjectionState state = wrapper.getInjectionState();
      assertThat(state.isContentLengthAdjusted()).isTrue();

      fixture.dispatcherType = DispatcherType.INCLUDE;
      Fixture.setContentLength(wrapper, setter, 1);
      assertThat(state.isContentLengthAdjusted()).isTrue();
      assertThat(fixture.contentLength).isEqualTo(INJECTED.length());

      fixture.dispatcherType = DispatcherType.REQUEST;
      wrapper.resetBuffer();
      assertThat(state.isContentLengthAdjusted()).isFalse();
      assertThat(fixture.contentLength).isEqualTo(HTML.length());
      fixture.write(wrapper, output, HTML);
      assertThat(fixture.content()).isEqualTo(INJECTED);
      assertThat(fixture.contentLength).isEqualTo(INJECTED.length());
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"header", "addHeader", "intHeader", "addIntHeader", "length", "long"})
  @SuppressWarnings("DirectInvocationOnMock")
  void repeatedSetterReconcilesContentLengthAfterRawReset(String setter) throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper wrapper = fixture.wrap();
    InjectionState state = wrapper.getInjectionState();

    fixture.response.reset();
    fixture.response.setContentLength(HTML.length());
    Fixture.setContentLength(wrapper, setter, HTML.length());

    assertThat(state.hasContentLength()).isTrue();
    assertThat(state.getContentLength()).isEqualTo(HTML.length());
    assertThat(state.isContentLengthAdjusted()).isFalse();
  }

  @Test
  void repeatedSetterPreservesAppliedContentLengthAdjustment() throws IOException {
    for (Output selectedOutput : Output.values()) {
      for (String selectedSetter :
          new String[] {"header", "addHeader", "intHeader", "addIntHeader", "length", "long"}) {
        Fixture fixture = new Fixture();
        Servlet5SnippetInjectingResponseWrapper wrapper = fixture.wrap();
        wrapper.setContentType("text/html");
        wrapper.setContentLength(HTML.length());
        fixture.write(wrapper, selectedOutput, HTML);
        InjectionState state = wrapper.getInjectionState();

        Fixture.setContentLength(wrapper, selectedSetter, INJECTED.length());

        assertThat(state.isContentLengthAdjusted()).isTrue();
        assertThat(state.getContentLength()).isEqualTo(INJECTED.length());
      }
    }
  }

  @Test
  void nullHeaderNamesAreDelegatedWithoutChangingContentLength() throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper wrapper = fixture.wrap();
    wrapper.setContentLength(HTML.length());
    InjectionState state = wrapper.getInjectionState();

    wrapper.setHeader(null, "value");
    wrapper.addHeader(null, "value");

    assertThat(fixture.contentLength).isEqualTo(HTML.length());
    assertThat(state.getContentLength()).isEqualTo(HTML.length());
    verify(fixture.response).setHeader(null, "value");
    verify(fixture.response).addHeader(null, "value");
  }

  @Test
  void failedWriterAcquisitionDoesNotDisableStreamInjection() throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper wrapper = fixture.wrap();
    wrapper.setContentType("text/html");
    ServletOutputStream output = wrapper.getOutputStream();
    assertThatIllegalStateException().isThrownBy(wrapper::getWriter);
    output.write(HTML.getBytes(UTF_8));
    assertThat(fixture.content()).isEqualTo(INJECTED);
  }

  @Test
  void resetBufferRetainsWriterOwnership() throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper wrapper = fixture.wrap();
    wrapper.setContentType("text/html");
    wrapper.getWriter();
    wrapper.resetBuffer();
    assertThatIllegalStateException().isThrownBy(wrapper::getOutputStream);
    assertThat(wrapper.getInjectionState().shouldProcessStreamWrite()).isFalse();
    fixture.write(wrapper, Output.WRITER, HTML);
    assertThat(fixture.content()).isEqualTo(INJECTED);
  }

  @Test
  @SuppressWarnings("DirectInvocationOnMock")
  void cachedWriterConsultsNativeOwnershipAfterRawReset() throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper wrapper = fixture.wrap();
    wrapper.getWriter();
    fixture.response.reset();
    fixture.response.getOutputStream();
    assertThatIllegalStateException().isThrownBy(wrapper::getWriter);
  }

  @Test
  @SuppressWarnings("DirectInvocationOnMock")
  void cachedWriterReplacedAfterRawResetAndEncodingChange() throws IOException {
    Fixture fixture = new Fixture();
    Servlet5SnippetInjectingResponseWrapper wrapper = fixture.wrap();
    PrintWriter old = wrapper.getWriter();
    fixture.response.reset();
    fixture.response.setCharacterEncoding("UTF-16LE");
    wrapper.setContentType("text/html");
    PrintWriter replacement = wrapper.getWriter();
    assertThat(replacement).isNotSameAs(old);
    replacement.write(HTML);
    replacement.flush();
    assertThat(new String(fixture.bytes.toByteArray(), UTF_16LE)).isEqualTo(INJECTED);
  }

  enum Output {
    STREAM,
    WRITER
  }

  private static class Fixture {
    final HttpServletRequest request = mock(HttpServletRequest.class);
    final HttpServletResponse response = mock(HttpServletResponse.class);
    final Map<String, Object> attributes = new HashMap<>();
    int stateAttributeUpdates;
    int streamStateAttributeUpdates;
    int requestAttributeGets;
    boolean failOutputStreamAcquisition;
    boolean assertNoStreamStateBeforeOutputAcquisition;
    DispatcherType dispatcherType = DispatcherType.REQUEST;
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    final OutputStreamSnippetInjectionHelper helper =
        new OutputStreamSnippetInjectionHelper(() -> SNIPPET);
    final ServletOutputStream stream =
        new ServletOutputStream() {
          @Override
          public boolean isReady() {
            return true;
          }

          @Override
          public void setWriteListener(WriteListener listener) {}

          @Override
          public void write(int b) throws IOException {
            StreamState state = ServletOutputStreamInjectionState.getInjectionState(this);
            if (state == null || !helper.handleWrite(state, this, b)) {
              bytes.write(b);
            }
          }

          @Override
          public void write(byte[] b, int off, int len) throws IOException {
            StreamState state = ServletOutputStreamInjectionState.getInjectionState(this);
            if (state == null || !helper.handleWrite(state, this, b, off, len)) {
              bytes.write(b, off, len);
            }
          }
        };
    String contentType;
    long contentLength = -1;
    Output output;
    PrintWriter writer;
    String encoding = UTF_8.name();

    Fixture() throws IOException {
      when(request.getAttribute(anyString()))
          .thenAnswer(invocation -> {
            requestAttributeGets++;
            return attributes.get(invocation.getArgument(0));
          });
      when(request.getDispatcherType()).thenAnswer(invocation -> dispatcherType);
      doAnswer(
              invocation -> {
                String name = invocation.getArgument(0);
                attributes.put(name, invocation.getArgument(1));
                if (name.endsWith(".state")) {
                  stateAttributeUpdates++;
                } else if (name.endsWith(".streamState")) {
                  streamStateAttributeUpdates++;
                }
                return null;
              })
          .when(request)
          .setAttribute(anyString(), any());
      doAnswer(
              invocation -> {
                attributes.remove(invocation.getArgument(0));
                return null;
              })
          .when(request)
          .removeAttribute(anyString());
      when(response.getContentType()).thenAnswer(invocation -> contentType);
      when(response.getHeader("Content-Length"))
          .thenAnswer(invocation -> contentLength == -1 ? null : String.valueOf(contentLength));
      when(response.getCharacterEncoding()).thenAnswer(invocation -> encoding);
      doAnswer(
              invocation -> {
                encoding = invocation.getArgument(0);
                return null;
              })
          .when(response)
          .setCharacterEncoding(anyString());
      doAnswer(
              invocation -> {
                contentType = invocation.getArgument(0);
                return null;
              })
          .when(response)
          .setContentType(anyString());
      doAnswer(
              invocation -> {
                if (dispatcherType != DispatcherType.INCLUDE) {
                  contentLength = ((Integer) invocation.getArgument(0)).longValue();
                }
                return null;
              })
          .when(response)
          .setContentLength(anyInt());
      doAnswer(
              invocation -> {
                if (dispatcherType != DispatcherType.INCLUDE) {
                  contentLength = Long.parseLong(invocation.getArgument(1));
                }
                return null;
              })
          .when(response)
          .setHeader(anyString(), anyString());
      doAnswer(
              invocation -> {
                if (dispatcherType != DispatcherType.INCLUDE) {
                  contentLength = Long.parseLong(invocation.getArgument(1));
                }
                return null;
              })
          .when(response)
          .addHeader(anyString(), anyString());
      doAnswer(
              invocation -> {
                if (dispatcherType != DispatcherType.INCLUDE) {
                  contentLength = ((Integer) invocation.getArgument(1)).longValue();
                }
                return null;
              })
          .when(response)
          .setIntHeader(anyString(), anyInt());
      doAnswer(
              invocation -> {
                if (dispatcherType != DispatcherType.INCLUDE) {
                  contentLength = ((Integer) invocation.getArgument(1)).longValue();
                }
                return null;
              })
          .when(response)
          .addIntHeader(anyString(), anyInt());
      when(response.getOutputStream())
          .thenAnswer(invocation -> {
            if (assertNoStreamStateBeforeOutputAcquisition) {
              assertThat(streamStateAttributeUpdates).isZero();
              assertThat(INJECTION_STATE.get(stream)).isNull();
            }
            if (failOutputStreamAcquisition) {
              failOutputStreamAcquisition = false;
              throw new IOException("stream acquisition failed");
            }
            if (output == Output.WRITER) {
              throw new IllegalStateException("Writer already acquired");
            }
            output = Output.STREAM;
            return stream;
          });
      when(response.getWriter())
          .thenAnswer(invocation -> {
            if (output == Output.STREAM) {
              throw new IllegalStateException("Stream already acquired");
            }
            output = Output.WRITER;
            if (writer == null) {
              writer = new PrintWriter(new OutputStreamWriter(stream, encoding));
            }
            return writer;
          });
      doAnswer(
              invocation -> {
                bytes.reset();
                Servlet5ResponseResetAdvice.onExit(response, "resetBuffer", null);
                return null;
              })
          .when(response)
          .resetBuffer();
      doAnswer(
              invocation -> {
                bytes.reset();
                contentLength = -1;
                contentType = null;
                output = null;
                writer = null;
                encoding = UTF_8.name();
                Servlet5ResponseResetAdvice.onExit(response, "reset", null);
                return null;
              })
          .when(response)
          .reset();
    }

    Servlet5SnippetInjectingResponseWrapper wrap() {
      return new Servlet5SnippetInjectingResponseWrapper(request, response, SNIPPET);
    }

    void recycle() {
      attributes.clear();
      bytes.reset();
      contentType = null;
      contentLength = -1;
      output = null;
      writer = null;
      encoding = UTF_8.name();
    }

    StreamState requestStreamState() {
      StreamStates states =
          (StreamStates)
              attributes.get(
                  Servlet5SnippetInjectingResponseWrapper.class.getName() + ".streamState");
      return states == null ? null : states.get(stream);
    }

    StreamStates requestStreamStates() {
      StreamStates states =
          (StreamStates)
              attributes.get(
                  Servlet5SnippetInjectingResponseWrapper.class.getName() + ".streamState");
      return requireNonNull(states);
    }

    void write(Servlet5SnippetInjectingResponseWrapper wrapper, Output output, String text)
        throws IOException {
      assertThat(wrapper.getResponse()).isSameAs(response);
      if (output == Output.STREAM) {
        wrapper.getOutputStream().write(text.getBytes(UTF_8));
      } else {
        wrapper.getWriter().write(text);
        wrapper.getWriter().flush();
      }
    }

    static void setContentLength(
        Servlet5SnippetInjectingResponseWrapper wrapper, String setter, int value) {
      switch (setter) {
        case "header":
          wrapper.setHeader("Content-Length", String.valueOf(value));
          break;
        case "addHeader":
          wrapper.addHeader("Content-Length", String.valueOf(value));
          break;
        case "intHeader":
          wrapper.setIntHeader("Content-Length", value);
          break;
        case "addIntHeader":
          wrapper.addIntHeader("Content-Length", value);
          break;
        case "length":
          wrapper.setContentLength(value);
          break;
        case "long":
          wrapper.setContentLengthLong(value);
          break;
        default:
          throw new IllegalArgumentException(setter);
      }
    }

    InjectionState requestState() {
      return (InjectionState)
          attributes.get(Servlet5SnippetInjectingResponseWrapper.class.getName() + ".state");
    }

    String content() {
      return new String(bytes.toByteArray(), UTF_8);
    }
  }
}
