/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai.internal;

import io.opentelemetry.semconv.SchemaUrls;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class GenAiSchemaUrls {

  public static final String SCHEMA_URL = SchemaUrls.V1_37_0;

  /**
   * Schema URL for the standalone {@code open-telemetry/semantic-conventions-genai} v0.1.0 release.
   */
  public static final String GEN_AI_V0_1_0_SCHEMA_URL =
      "https://opentelemetry.io/schemas/semconv-genai-dev/0.1.0-dev";

  private GenAiSchemaUrls() {}
}
