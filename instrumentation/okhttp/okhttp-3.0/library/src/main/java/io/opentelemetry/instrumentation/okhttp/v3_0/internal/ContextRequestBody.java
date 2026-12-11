/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.okhttp.v3_0.internal;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.tooling.muzzle.NoMuzzle;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import javax.annotation.Nullable;
import okhttp3.MediaType;
import okhttp3.RequestBody;
import okio.BufferedSink;

class ContextRequestBody extends RequestBody {

  @Nullable private static final Method IS_DUPLEX = findMethod("isDuplex");
  @Nullable private static final Method IS_ONE_SHOT = findMethod("isOneShot");
  @Nullable private static final Class<?> LEGACY_DUPLEX = findLegacyDuplex();

  @Nullable
  private static Class<?> findLegacyDuplex() {
    try {
      return Class.forName(
          "okhttp3.internal.duplex.DuplexRequestBody", false, RequestBody.class.getClassLoader());
    } catch (ClassNotFoundException ignored) {
      return null;
    }
  }

  static RequestBody wrap(RequestBody body, Context context) {
    if (LEGACY_DUPLEX != null && LEGACY_DUPLEX.isInstance(body)) {
      return wrapLegacyDuplex(body, context);
    }
    return new ContextRequestBody(body, context);
  }

  @NoMuzzle
  private static RequestBody wrapLegacyDuplex(RequestBody body, Context context) {
    return LegacyDuplexContextRequestBody.wrap(body, context);
  }

  @Nullable
  private static Method findMethod(String name) {
    try {
      return RequestBody.class.getMethod(name);
    } catch (NoSuchMethodException ignored) {
      return null;
    }
  }

  private final RequestBody delegate;
  private final Context context;

  ContextRequestBody(RequestBody delegate, Context context) {
    this.delegate = delegate;
    this.context = context;
  }

  @Override
  @Nullable
  public MediaType contentType() {
    try (Scope ignored = context.makeCurrent()) {
      return delegate.contentType();
    }
  }

  @Override
  public long contentLength() throws IOException {
    try (Scope ignored = context.makeCurrent()) {
      return delegate.contentLength();
    }
  }

  @Override
  public void writeTo(BufferedSink sink) throws IOException {
    try (Scope ignored = context.makeCurrent()) {
      delegate.writeTo(sink);
    }
  }

  // These methods were added after the compile-only OkHttp 3.11 API.
  public boolean isDuplex() {
    return invokeFlag(IS_DUPLEX);
  }

  public boolean isOneShot() {
    return invokeFlag(IS_ONE_SHOT);
  }

  private boolean invokeFlag(@Nullable Method method) {
    if (method == null) {
      return false;
    }
    try (Scope ignored = context.makeCurrent()) {
      return (boolean) method.invoke(delegate);
    } catch (IllegalAccessException e) {
      throw new IllegalStateException(e);
    } catch (InvocationTargetException e) {
      Throwable cause = e.getCause();
      if (cause instanceof RuntimeException) {
        throw (RuntimeException) cause;
      }
      if (cause instanceof Error) {
        throw (Error) cause;
      }
      throw new IllegalStateException(cause);
    }
  }
}
