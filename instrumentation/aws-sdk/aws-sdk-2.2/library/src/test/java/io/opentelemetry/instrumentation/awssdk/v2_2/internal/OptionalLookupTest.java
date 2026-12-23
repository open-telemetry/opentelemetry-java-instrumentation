/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import static java.lang.invoke.MethodType.methodType;
import static java.util.Collections.emptyMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.awssdk.v2_2.AwsSdkTelemetry;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import java.lang.invoke.MethodHandles;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import software.amazon.awssdk.awscore.DefaultAwsResponseMetadata;
import software.amazon.awssdk.core.SdkResponse;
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
  void ordinaryRequestDoesNotProbeOtherServices() throws Throwable {
    List<String> lookups = new ArrayList<>();
    String packageName = AwsSdkTelemetry.class.getPackage().getName() + ".";
    URL classes = AwsSdkTelemetry.class.getProtectionDomain().getCodeSource().getLocation();
    try (URLClassLoader loader =
        new URLClassLoader(new URL[] {classes}, getClass().getClassLoader()) {
          @Override
          protected synchronized Class<?> loadClass(String name, boolean resolve)
              throws ClassNotFoundException {
            if (name.equals(packageName + "internal.SqsImpl")
                || name.equals(packageName + "internal.SnsImpl")
                || name.equals(packageName + "internal.LambdaImpl")
                || name.equals(packageName + "internal.BedrockRuntimeImpl")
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
      Class<?> telemetryClass = loader.loadClass(AwsSdkTelemetry.class.getName());
      // Exact lookups avoid resolving the optional client types in other public methods.
      MethodHandles.Lookup lookup = MethodHandles.publicLookup();
      Object telemetry =
          lookup
              .findStatic(telemetryClass, "create", methodType(telemetryClass, OpenTelemetry.class))
              .invoke(testing.getOpenTelemetry());
      ExecutionInterceptor interceptor =
          (ExecutionInterceptor)
              lookup
                  .findVirtual(
                      telemetryClass,
                      "createExecutionInterceptor",
                      methodType(ExecutionInterceptor.class))
                  .invoke(telemetry);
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

      SdkResponse response =
          GetObjectResponse.builder()
              .responseMetadata(DefaultAwsResponseMetadata.create(emptyMap()))
              .build();
      AfterExecution afterExecution = mock(AfterExecution.class);
      when(afterExecution.response()).thenReturn(response);
      when(afterExecution.httpRequest()).thenReturn(httpRequest);
      when(afterExecution.httpResponse())
          .thenReturn(SdkHttpResponse.builder().statusCode(200).build());
      interceptor.afterExecution(afterExecution, attributes);

      assertThat(lookups).isEmpty();
      testing.waitAndAssertTraces(
          trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("S3.GetObject")));
    }
  }
}
