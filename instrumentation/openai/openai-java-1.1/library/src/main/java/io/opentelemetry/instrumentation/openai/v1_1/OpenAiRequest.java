/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

/** A request together with the server address of the client that sends it. */
interface OpenAiRequest {

  OpenAiServerAddress getServerAddress();
}
