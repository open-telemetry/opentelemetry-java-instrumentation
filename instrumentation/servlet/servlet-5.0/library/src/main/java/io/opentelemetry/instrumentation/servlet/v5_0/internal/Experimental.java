/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.servlet.v5_0.internal;

import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.servlet.v5_0.ServletTelemetryBuilder;
import java.util.function.BiConsumer;
import javax.annotation.Nullable;

/**
 * This class is internal and experimental. Its APIs are unstable and can change at any time. Its
 * APIs (or a version of them) may be promoted to the public stable API in the future, but no
 * guarantees are made.
 */
public final class Experimental {

  @Nullable
  private static volatile BiConsumer<ServletTelemetryBuilder, Boolean> setEmitExperimentalTelemetry;

  @Nullable
  private static volatile BiConsumer<ServletTelemetryBuilder, Boolean>
      setAddTraceIdRequestAttribute;

  @Nullable private static volatile BiConsumer<ServletTelemetryBuilder, Boolean> setCaptureUserName;

  @Nullable
  private static volatile BiConsumer<ServletTelemetryBuilder, IncludeExclude> setRequestParameters;

  @Nullable
  private static volatile BiConsumer<ServletTelemetryBuilder, Boolean> setCaptureRequestBodyEnabled;

  @Nullable
  private static volatile BiConsumer<ServletTelemetryBuilder, Integer> setCaptureRequestBodyMaxSize;

  @Nullable
  private static volatile BiConsumer<ServletTelemetryBuilder, IncludeExclude>
      setCaptureRequestBodyMediaTypes;

  /**
   * Sets whether experimental HTTP telemetry should be emitted.
   *
   * @param builder the telemetry builder
   * @param emitExperimentalTelemetry {@code true} to emit experimental telemetry
   */
  public static void setEmitExperimentalTelemetry(
      ServletTelemetryBuilder builder, boolean emitExperimentalTelemetry) {
    if (setEmitExperimentalTelemetry != null) {
      setEmitExperimentalTelemetry.accept(builder, emitExperimentalTelemetry);
    }
  }

  /**
   * Sets whether to add {@code trace_id} and {@code span_id} as a request attribute.
   *
   * @param builder the telemetry builder
   * @param traceIdRequestAttributeEnabled {@code true} to add trace ID and span ID as request
   *     attributes
   * @see jakarta.servlet.ServletRequest#setAttribute(String, Object)
   */
  public static void setTraceIdRequestAttributeEnabled(
      ServletTelemetryBuilder builder, boolean traceIdRequestAttributeEnabled) {
    if (setAddTraceIdRequestAttribute != null) {
      setAddTraceIdRequestAttribute.accept(builder, traceIdRequestAttributeEnabled);
    }
  }

  /**
   * Sets whether to capture the {@code user.name} span attribute.
   *
   * @param builder the telemetry builder
   * @param captureUserName {@code true} to capture {@code user.name}
   */
  public static void setCaptureUserName(ServletTelemetryBuilder builder, boolean captureUserName) {
    if (setCaptureUserName != null) {
      setCaptureUserName.accept(builder, captureUserName);
    }
  }

  /**
   * Sets which request parameters should be captured as span attributes.
   *
   * <p>Request parameters will be captured as attributes with the format {@code
   * servlet.request.parameter.<name>}.
   *
   * <p>Parameter names and selector patterns are matched case-sensitively. {@code ?} matches any
   * single character and {@code *} matches any number of characters, including none. Excluded
   * patterns take precedence over included patterns. No request parameters are captured unless
   * included or excluded patterns are configured, and {@code *} captures all request parameters. If
   * only excluded patterns are configured, all other request parameters are captured.
   *
   * @param builder the telemetry builder
   * @param requestParameters request parameter selector
   * @see jakarta.servlet.ServletRequest#getParameterNames()
   * @see jakarta.servlet.ServletRequest#getParameterValues(String)
   */
  public static void setRequestParameters(
      ServletTelemetryBuilder builder, IncludeExclude requestParameters) {
    if (setRequestParameters != null) {
      setRequestParameters.accept(builder, requestParameters);
    }
  }

  /**
   * Sets whether to capture the request body, as read through {@code getInputStream()}, in the
   * {@code http.request.body.content} span attribute.
   *
   * @param builder the telemetry builder
   * @param enabled {@code true} to capture the request body
   */
  public static void setCaptureRequestBodyEnabled(
      ServletTelemetryBuilder builder, boolean enabled) {
    if (setCaptureRequestBodyEnabled != null) {
      setCaptureRequestBodyEnabled.accept(builder, enabled);
    }
  }

  /**
   * Sets the maximum number of request body bytes to capture.
   *
   * @param builder the telemetry builder
   * @param maxSize the maximum size, the default is used if {@code <= 0}
   */
  public static void setCaptureRequestBodyMaxSize(ServletTelemetryBuilder builder, int maxSize) {
    if (setCaptureRequestBodyMaxSize != null) {
      setCaptureRequestBodyMaxSize.accept(builder, maxSize);
    }
  }

  /**
   * Sets the case-insensitive media type patterns of the request bodies to capture. An empty
   * selector restores the defaults.
   *
   * @param builder the telemetry builder
   * @param mediaTypes the media type selector
   */
  public static void setCaptureRequestBodyMediaTypes(
      ServletTelemetryBuilder builder, IncludeExclude mediaTypes) {
    if (setCaptureRequestBodyMediaTypes != null) {
      setCaptureRequestBodyMediaTypes.accept(builder, mediaTypes);
    }
  }

  public static void internalSetEmitExperimentalTelemetry(
      BiConsumer<ServletTelemetryBuilder, Boolean> setEmitExperimentalTelemetry) {
    Experimental.setEmitExperimentalTelemetry = setEmitExperimentalTelemetry;
  }

  public static void internalSetAddTraceIdRequestAttribute(
      BiConsumer<ServletTelemetryBuilder, Boolean> setAddTraceIdRequestAttribute) {
    Experimental.setAddTraceIdRequestAttribute = setAddTraceIdRequestAttribute;
  }

  public static void internalSetCaptureUserName(
      BiConsumer<ServletTelemetryBuilder, Boolean> setCaptureUserName) {
    Experimental.setCaptureUserName = setCaptureUserName;
  }

  public static void internalSetRequestParameters(
      BiConsumer<ServletTelemetryBuilder, IncludeExclude> setRequestParameters) {
    Experimental.setRequestParameters = setRequestParameters;
  }

  public static void internalSetCaptureRequestBodyEnabled(
      BiConsumer<ServletTelemetryBuilder, Boolean> setCaptureRequestBodyEnabled) {
    Experimental.setCaptureRequestBodyEnabled = setCaptureRequestBodyEnabled;
  }

  public static void internalSetCaptureRequestBodyMaxSize(
      BiConsumer<ServletTelemetryBuilder, Integer> setCaptureRequestBodyMaxSize) {
    Experimental.setCaptureRequestBodyMaxSize = setCaptureRequestBodyMaxSize;
  }

  public static void internalSetCaptureRequestBodyMediaTypes(
      BiConsumer<ServletTelemetryBuilder, IncludeExclude> setCaptureRequestBodyMediaTypes) {
    Experimental.setCaptureRequestBodyMediaTypes = setCaptureRequestBodyMediaTypes;
  }

  private Experimental() {}
}
