/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.servlet.common.internal;

import static java.util.Collections.emptyList;
import static java.util.logging.Level.WARNING;
import static java.util.stream.Collectors.toList;

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import io.opentelemetry.api.config.DeclarativeConfigProperties;
import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.api.config.IncludeExcludeBuilder;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;
import javax.annotation.Nullable;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public class BodyCaptureConfig {

  private static final Logger logger = Logger.getLogger(BodyCaptureConfig.class.getName());

  private static final int DEFAULT_CAPTURE_REQUEST_BODY_MAX_SIZE = 1024;

  private static final IncludeExclude DEFAULT_MEDIA_TYPES =
      IncludeExclude.builder()
          .setIncluded("text/*", "*/json", "*+json", "*/xml", "*+xml", "*/yaml", "*+yaml")
          .build();

  private boolean enabled;
  private int maxSize;
  private IncludeExclude mediaTypes;

  private BodyCaptureConfig() {
    this.enabled = false;
    this.maxSize = DEFAULT_CAPTURE_REQUEST_BODY_MAX_SIZE;
    this.mediaTypes = DEFAULT_MEDIA_TYPES;
  }

  /**
   * Creates a configuration with body capture disabled and default max size and media types.
   *
   * @return the default configuration
   */
  public static BodyCaptureConfig createDefault() {
    return new BodyCaptureConfig();
  }

  /**
   * Returns a copy of this configuration, which is not affected by later changes to this instance.
   *
   * @return a copy of this configuration
   */
  public BodyCaptureConfig copy() {
    BodyCaptureConfig result = new BodyCaptureConfig();
    result.enabled = enabled;
    result.maxSize = maxSize;
    result.mediaTypes = mediaTypes;
    return result;
  }

  public static BodyCaptureConfig fromDeclarativeConfig(
      @Nullable DeclarativeConfigProperties baseConfig) {
    BodyCaptureConfig result = createDefault();
    if (baseConfig == null) {
      return result;
    }
    result.setEnabled(baseConfig.getBoolean("enabled", false));
    int maxSize = baseConfig.getInt("max_size", DEFAULT_CAPTURE_REQUEST_BODY_MAX_SIZE);
    if (maxSize <= 0) {
      logger.log(
          WARNING,
          "Invalid request body capture max size {0}, using default value {1}",
          new Object[] {maxSize, DEFAULT_CAPTURE_REQUEST_BODY_MAX_SIZE});
      maxSize = DEFAULT_CAPTURE_REQUEST_BODY_MAX_SIZE;
    }
    result.setMaxSize(maxSize);

    DeclarativeConfigProperties mediaTypesConfig = baseConfig.get("media_types");
    if (mediaTypesConfig != null) {
      List<String> included = mediaTypesConfig.getScalarList("included", String.class);
      List<String> excluded = mediaTypesConfig.getScalarList("excluded", String.class);
      IncludeExcludeBuilder mediaTypesBuilder = IncludeExclude.builder();
      mediaTypesBuilder.setIncluded(included != null ? included : emptyList());
      mediaTypesBuilder.setExcluded(excluded != null ? excluded : emptyList());
      result.setMediaTypes(mediaTypesBuilder.build());
    }
    return result;
  }

  /**
   * Returns whether request body capture is enabled.
   *
   * @return {@code true} if enabled
   */
  public boolean isEnabled() {
    return enabled;
  }

  /**
   * Enables or disables request body capture.
   *
   * @param enabled {@code true} to enable
   * @return this
   */
  @CanIgnoreReturnValue
  public BodyCaptureConfig setEnabled(boolean enabled) {
    this.enabled = enabled;
    return this;
  }

  /**
   * Returns the maximum body size to capture.
   *
   * @return the maximum size in bytes, always {@code >= 1}
   */
  public int getMaxSize() {
    return maxSize;
  }

  /**
   * Sets the maximum body size.
   *
   * @param maxSize the maximum size in bytes, the default is used if {@code <= 0}
   * @return this
   */
  @CanIgnoreReturnValue
  public BodyCaptureConfig setMaxSize(int maxSize) {
    this.maxSize = maxSize <= 0 ? DEFAULT_CAPTURE_REQUEST_BODY_MAX_SIZE : maxSize;
    return this;
  }

  /**
   * Sets the media type patterns, normalized to lower case.
   *
   * @param mediaTypes the patterns, the defaults are used if empty
   * @return this
   */
  @CanIgnoreReturnValue
  public BodyCaptureConfig setMediaTypes(IncludeExclude mediaTypes) {
    if (mediaTypes.isEmpty()) {
      this.mediaTypes = DEFAULT_MEDIA_TYPES;
      return this;
    }
    this.mediaTypes =
        IncludeExclude.builder()
            .setIncluded(normalizeMediaTypePatterns(mediaTypes.getIncluded()))
            .setExcluded(normalizeMediaTypePatterns(mediaTypes.getExcluded()))
            .build();
    return this;
  }

  private static List<String> normalizeMediaTypePatterns(List<String> patterns) {
    return patterns.stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(toList());
  }

  /**
   * Returns the media type patterns to capture.
   *
   * @return the media type patterns
   */
  public IncludeExclude getMediaTypes() {
    return mediaTypes;
  }
}
