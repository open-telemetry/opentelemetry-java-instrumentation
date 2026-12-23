/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v1_11.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.AmazonWebServiceRequest;
import com.amazonaws.DefaultRequest;
import com.amazonaws.Response;
import com.amazonaws.handlers.RequestHandler2;
import com.amazonaws.services.s3.model.GetObjectRequest;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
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
    String packageName = TracingRequestHandler.class.getPackage().getName() + ".";
    URL classes = TracingRequestHandler.class.getProtectionDomain().getCodeSource().getLocation();
    try (URLClassLoader loader =
        new URLClassLoader(new URL[] {classes}, getClass().getClassLoader()) {
          @Override
          protected synchronized Class<?> loadClass(String name, boolean resolve)
              throws ClassNotFoundException {
            if (name.equals(packageName + "SqsImpl")) {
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
      Instrumenter<Object, Object> instrumenter =
          Instrumenter.<Object, Object>builder(
                  testing.getOpenTelemetry(), "test", request -> "request")
              .buildInstrumenter();
      RequestHandler2 handler =
          (RequestHandler2)
              loader
                  .loadClass(TracingRequestHandler.class.getName())
                  .getConstructors()[0]
                  .newInstance(
                      instrumenter,
                      instrumenter,
                      instrumenter,
                      instrumenter,
                      instrumenter,
                      instrumenter,
                      instrumenter,
                      true);
      AmazonWebServiceRequest originalRequest = new GetObjectRequest("bucket", "key");
      assertThat(handler.beforeMarshalling(originalRequest)).isSameAs(originalRequest);
      DefaultRequest<AmazonWebServiceRequest> request =
          new DefaultRequest<>(originalRequest, "Amazon S3");
      handler.beforeRequest(request);
      handler.afterResponse(request, new Response<>(new Object(), null));

      assertThat(lookups).isEmpty();
    }
  }
}
