/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

final class GenAiAttributes {

  static final class GenAiOperationNameIncubatingValues {
    // copied from GenAiIncubatingAttributes.GenAiOperationNameIncubatingValues
    static final String CHAT = "chat";
    static final String EMBEDDINGS = "embeddings";

    private GenAiOperationNameIncubatingValues() {}
  }

  static final class GenAiProviderNameIncubatingValues {
    // copied from GenAiIncubatingAttributes.GenAiProviderNameIncubatingValues
    static final String OPENAI = "openai";

    private GenAiProviderNameIncubatingValues() {}
  }

  private GenAiAttributes() {}
}
