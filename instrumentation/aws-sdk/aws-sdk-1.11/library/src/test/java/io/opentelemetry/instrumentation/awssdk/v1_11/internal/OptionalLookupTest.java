/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v1_11.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.DefaultRequest;
import com.amazonaws.Response;
import com.amazonaws.handlers.RequestHandler2;
import com.amazonaws.http.HttpMethodName;
import com.amazonaws.http.HttpResponse;
import com.amazonaws.services.s3.model.GetObjectRequest;
import com.amazonaws.services.s3.model.S3Object;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.awssdk.v1_11.AwsSdkTelemetry;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class OptionalLookupTest {
  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @Test
  void ordinaryRequestDoesNotProbeSqs() throws Exception {
    List<String> lookups = new ArrayList<>();
    String packageName = AwsSdkTelemetry.class.getPackage().getName() + ".";
    URL classes = AwsSdkTelemetry.class.getProtectionDomain().getCodeSource().getLocation();
    try (URLClassLoader loader =
        new URLClassLoader(new URL[] {classes}, getClass().getClassLoader()) {
          @Override
          protected synchronized Class<?> loadClass(String name, boolean resolve)
              throws ClassNotFoundException {
            if (name.equals(packageName + "internal.SqsImpl")) {
              lookups.add(name);
              throw new ClassNotFoundException(name);
            }
            if (name.startsWith(packageName)) {
              Class<?> loaded = findLoadedClass(name);
              if (loaded == null) {
                loaded = findClass(name);
              }
              if (resolve) {
                resolveClass(loaded);
              }
              return loaded;
            }
            return super.loadClass(name, resolve);
          }
        }) {
      Class<?> telemetryClass = loader.loadClass(AwsSdkTelemetry.class.getName());
      Object telemetry =
          telemetryClass
              .getMethod("create", OpenTelemetry.class)
              .invoke(null, testing.getOpenTelemetry());
      RequestHandler2 handler =
          (RequestHandler2) telemetryClass.getMethod("createRequestHandler").invoke(telemetry);
      GetObjectRequest originalRequest = new GetObjectRequest("bucket", "key");
      assertThat(handler.beforeMarshalling(originalRequest)).isSameAs(originalRequest);
      DefaultRequest<GetObjectRequest> request = new DefaultRequest<>(originalRequest, "Amazon S3");
      request.setEndpoint(URI.create("https://s3.example.com"));
      request.setHttpMethod(HttpMethodName.GET);
      handler.beforeRequest(request);
      HttpResponse response = new HttpResponse(request, null);
      response.setStatusCode(200);
      handler.afterResponse(request, new Response<>(new S3Object(), response));

      assertThat(lookups).isEmpty();
      testing.waitAndAssertTraces(
          trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("S3.GetObject")));
    }
  }
}
