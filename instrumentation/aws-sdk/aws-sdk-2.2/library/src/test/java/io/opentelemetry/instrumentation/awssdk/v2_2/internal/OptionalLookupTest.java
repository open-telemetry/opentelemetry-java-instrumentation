/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import static java.util.Collections.emptyMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import software.amazon.awssdk.awscore.DefaultAwsResponseMetadata;
import software.amazon.awssdk.core.interceptor.Context.AfterExecution;
import software.amazon.awssdk.core.interceptor.Context.BeforeTransmission;
import software.amazon.awssdk.core.interceptor.Context.ModifyRequest;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;
import software.amazon.awssdk.core.interceptor.ExecutionInterceptor;
import software.amazon.awssdk.core.interceptor.SdkExecutionAttribute;
import software.amazon.awssdk.http.SdkHttpMethod;
import software.amazon.awssdk.http.SdkHttpRequest;
import software.amazon.awssdk.http.SdkHttpResponse;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;

class OptionalLookupTest {
  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @Test
  void ordinaryRequestDoesNotProbeOtherServices() throws Exception {
    List<String> lookups = new ArrayList<>();
    String packageName = TracingExecutionInterceptor.class.getPackage().getName() + ".";
    URL classes =
        TracingExecutionInterceptor.class.getProtectionDomain().getCodeSource().getLocation();
    try (URLClassLoader loader =
        new URLClassLoader(new URL[] {classes}, getClass().getClassLoader()) {
          @Override
          protected synchronized Class<?> loadClass(String name, boolean resolve)
              throws ClassNotFoundException {
            if (name.equals(packageName + "SqsImpl")
                || name.equals(packageName + "SnsImpl")
                || name.equals(packageName + "LambdaImpl")
                || name.equals(packageName + "BedrockRuntimeImpl")
                || name.equals(
                    "software.amazon.awssdk.services.bedrockruntime.model.ConverseRequest")) {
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
      ExecutionInterceptor interceptor =
          (ExecutionInterceptor)
              loader
                  .loadClass(TracingExecutionInterceptor.class.getName())
                  .getConstructors()[0]
                  .newInstance(
                      instrumenter,
                      instrumenter,
                      instrumenter,
                      instrumenter,
                      instrumenter,
                      instrumenter,
                      instrumenter,
                      instrumenter,
                      instrumenter,
                      testing.getOpenTelemetry().getLogsBridge().loggerBuilder("test").build(),
                      false,
                      null,
                      false,
                      false,
                      false,
                      true);
      ExecutionAttributes attributes = new ExecutionAttributes();
      attributes.putAttribute(SdkExecutionAttribute.SERVICE_NAME, "S3");
      attributes.putAttribute(SdkExecutionAttribute.OPERATION_NAME, "GetObject");
      GetObjectRequest request = GetObjectRequest.builder().bucket("bucket").key("key").build();
      ModifyRequest modifyRequest = mock(ModifyRequest.class);
      when(modifyRequest.request()).thenReturn(request);
      assertThat(interceptor.modifyRequest(modifyRequest, attributes)).isSameAs(request);

      SdkHttpRequest httpRequest =
          SdkHttpRequest.builder()
              .uri(URI.create("https://s3.example.com/bucket/key"))
              .method(SdkHttpMethod.GET)
              .build();
      BeforeTransmission beforeTransmission = mock(BeforeTransmission.class);
      when(beforeTransmission.httpRequest()).thenReturn(httpRequest);
      interceptor.beforeTransmission(beforeTransmission, attributes);

      GetObjectResponse response =
          GetObjectResponse.builder()
              .responseMetadata(DefaultAwsResponseMetadata.create(emptyMap()))
              .build();
      AfterExecution afterExecution = mock(AfterExecution.class);
      when(afterExecution.request()).thenReturn(request);
      when(afterExecution.response()).thenReturn(response);
      when(afterExecution.httpRequest()).thenReturn(httpRequest);
      when(afterExecution.httpResponse())
          .thenReturn(SdkHttpResponse.builder().statusCode(200).build());
      interceptor.afterExecution(afterExecution, attributes);

      assertThat(lookups).isEmpty();
    }
  }
}
