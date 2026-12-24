/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.nats.v2_17.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class NatsSubjectTest {

  @ParameterizedTest
  @ValueSource(strings = {"foo*bar", "foo>bar"})
  void testEmbeddedWildcardCharactersAreNotWildcards(String subject) {
    assertThat(NatsSubject.hasWildcard(subject)).isFalse();
  }
}
