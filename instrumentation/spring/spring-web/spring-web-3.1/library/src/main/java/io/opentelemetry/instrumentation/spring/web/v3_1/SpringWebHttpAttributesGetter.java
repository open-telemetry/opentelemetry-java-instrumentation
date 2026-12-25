/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.web.v3_1;

import io.opentelemetry.instrumentation.api.internal.HttpConstants;
import io.opentelemetry.instrumentation.api.semconv.http.HttpClientAttributesGetter;
import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URI;
import java.util.Collection;
import java.util.List;
import javax.annotation.Nullable;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpResponse;

class SpringWebHttpAttributesGetter
    implements HttpClientAttributesGetter<HttpRequest, ClientHttpResponse> {

  @Nullable private static final MethodHandle GET_STATUS_CODE;
  @Nullable private static final MethodHandle STATUS_CODE_VALUE;

  static {
    MethodHandles.Lookup lookup = MethodHandles.publicLookup();

    MethodHandle getStatusCode = null;
    MethodHandle statusCodeValue = null;
    Class<?> httpStatusCodeClass = null;

    try {
      httpStatusCodeClass =
          Class.forName(
              "org.springframework.http.HttpStatusCode",
              false,
              ClientHttpResponse.class.getClassLoader());
    } catch (ClassNotFoundException ignored) {
      try {
        httpStatusCodeClass =
            Class.forName(
                "org.springframework.http.HttpStatus",
                false,
                ClientHttpResponse.class.getClassLoader());
      } catch (ClassNotFoundException ignore) {
        // ignored
      }
    }

    if (httpStatusCodeClass != null) {
      try {
        getStatusCode =
            lookup.findVirtual(
                ClientHttpResponse.class,
                "getStatusCode",
                MethodType.methodType(httpStatusCodeClass));
        statusCodeValue =
            lookup.findVirtual(httpStatusCodeClass, "value", MethodType.methodType(int.class));
      } catch (NoSuchMethodException | IllegalAccessException ignored) {
        // ignored
      }
    }

    GET_STATUS_CODE = getStatusCode;
    STATUS_CODE_VALUE = statusCodeValue;
  }

  @Override
  public String getHttpRequestMethod(HttpRequest httpRequest) {
    return httpRequest.getMethod().name();
  }

  @Override
  public String getUrlFull(HttpRequest httpRequest) {
    return httpRequest.getURI().toString();
  }

  @Override
  public List<String> getHttpRequestHeader(HttpRequest httpRequest, String name) {
    return HeaderUtil.getHeader(httpRequest.getHeaders(), name);
  }

  @Override
  public Collection<String> getHttpRequestHeaderNames(HttpRequest httpRequest) {
    return HeaderUtil.getHeaderNames(httpRequest.getHeaders());
  }

  @Override
  @Nullable
  public Integer getHttpResponseStatusCode(
      HttpRequest httpRequest, ClientHttpResponse clientHttpResponse, @Nullable Throwable error) {

    if (GET_STATUS_CODE == null || STATUS_CODE_VALUE == null) {
      return null;
    }

    try {
      Object statusCode = GET_STATUS_CODE.invoke(clientHttpResponse);
      return (int) STATUS_CODE_VALUE.invoke(statusCode);
    } catch (Throwable ignored) {
      return null;
    }
  }

  static void resolveStatusCode(ClientHttpResponse response) throws IOException {
    if (GET_STATUS_CODE == null) {
      return;
    }
    try {
      GET_STATUS_CODE.invoke(response);
    } catch (IllegalArgumentException ignored) {
      // Pre-Spring-6 getStatusCode() throws IllegalArgumentException for non-enum status codes
      // (e.g. 299)
    } catch (IOException | RuntimeException | Error e) {
      throw e;
    } catch (Throwable t) {
      throw new IOException(t);
    }
  }

  @Override
  public List<String> getHttpResponseHeader(
      HttpRequest httpRequest, ClientHttpResponse clientHttpResponse, String name) {
    return HeaderUtil.getHeader(clientHttpResponse.getHeaders(), name);
  }

  @Override
  public Collection<String> getHttpResponseHeaderNames(
      HttpRequest httpRequest, ClientHttpResponse clientHttpResponse) {
    return HeaderUtil.getHeaderNames(clientHttpResponse.getHeaders());
  }

  @Override
  @Nullable
  public String getServerAddress(HttpRequest httpRequest) {
    return httpRequest.getURI().getHost();
  }

  @Override
  @Nullable
  public Integer getServerPort(HttpRequest httpRequest) {
    URI uri = httpRequest.getURI();
    return HttpConstants.portOrDefaultFromScheme(uri.getPort(), uri.getScheme());
  }
}
