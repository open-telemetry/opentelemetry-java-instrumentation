/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.okhttp.v3_0.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.MediaType;
import okhttp3.RequestBody;
import okio.Buffer;
import okio.BufferedSink;
import org.junit.jupiter.api.Test;

class ContextRequestBodyTest {

  private static final ContextKey<String> VALUE = ContextKey.named("body-context");

  @Test
  void delegatesWithoutBufferingOrChangingMetadataAndRestoresContext() throws IOException {
    Context caller = Context.root().with(VALUE, "caller");
    AtomicInteger writes = new AtomicInteger();
    Buffer sink = new Buffer();
    RequestBody body =
        new RequestBody() {
          @Override
          public MediaType contentType() {
            assertThat(Context.current()).isSameAs(caller);
            return MediaType.parse("text/plain");
          }

          @Override
          public long contentLength() {
            assertThat(Context.current()).isSameAs(caller);
            return -1;
          }

          @Override
          public void writeTo(BufferedSink target) throws IOException {
            assertThat(Context.current()).isSameAs(caller);
            assertThat(target).isSameAs(sink);
            writes.incrementAndGet();
            target.writeUtf8("body");
          }
        };
    ContextRequestBody wrapper = new ContextRequestBody(body, caller);
    Context transport = Context.root().with(VALUE, "transport");
    try (Scope ignored = transport.makeCurrent()) {
      assertThat(wrapper.contentType()).isEqualTo(MediaType.parse("text/plain"));
      assertThat(wrapper.contentLength()).isEqualTo(-1);
      wrapper.writeTo(sink);
      wrapper.writeTo(sink);
      assertThat(Context.current()).isSameAs(transport);
    }
    assertThat(sink.readUtf8()).isEqualTo("bodybody");
    assertThat(writes).hasValue(2);
  }

  @Test
  void preservesWriteFailureAndRestoresContext() {
    IOException failure = new IOException("body failed");
    ContextRequestBody wrapper =
        new ContextRequestBody(
            new RequestBody() {
              @Override
              public MediaType contentType() {
                return null;
              }

              @Override
              public void writeTo(BufferedSink sink) throws IOException {
                throw failure;
              }
            },
            Context.root());
    Context transport = Context.root().with(VALUE, "transport");
    try (Scope ignored = transport.makeCurrent()) {
      assertThatThrownBy(() -> wrapper.writeTo(new Buffer())).isSameAs(failure);
      assertThat(Context.current()).isSameAs(transport);
    }
  }

  @Test
  void delegatesNewerBodyFlagsWhenAvailable() {
    Context caller = Context.root().with(VALUE, "caller");
    RequestBody body =
        new RequestBody() {
          @Override
          public MediaType contentType() {
            return null;
          }

          @Override
          public void writeTo(BufferedSink sink) {}

          // Not present in the baseline API.
          @SuppressWarnings({"EffectivelyPrivate", "MissingOverride", "UnusedMethod"})
          public boolean isDuplex() {
            assertThat(Context.current()).isSameAs(caller);
            return true;
          }

          @SuppressWarnings({"EffectivelyPrivate", "MissingOverride", "UnusedMethod"})
          public boolean isOneShot() {
            assertThat(Context.current()).isSameAs(caller);
            return true;
          }
        };
    ContextRequestBody wrapper = new ContextRequestBody(body, caller);
    assertThat(wrapper.isDuplex()).isEqualTo(hasMethod("isDuplex"));
    assertThat(wrapper.isOneShot()).isEqualTo(hasMethod("isOneShot"));
  }

  private static boolean hasMethod(String name) {
    try {
      RequestBody.class.getMethod(name);
      return true;
    } catch (NoSuchMethodException ignored) {
      return false;
    }
  }
}
