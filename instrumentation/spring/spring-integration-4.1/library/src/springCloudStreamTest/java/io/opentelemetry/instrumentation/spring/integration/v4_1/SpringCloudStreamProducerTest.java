/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.integration.v4_1;

import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.javaagent.instrumentation.spring.integration.v4_1.AbstractSpringCloudStreamProducerTest;
import org.junit.jupiter.api.extension.RegisterExtension;

class SpringCloudStreamProducerTest extends AbstractSpringCloudStreamProducerTest {
  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  SpringCloudStreamProducerTest() {
    super(testing, GlobalInterceptorWithProducerSpanSpringConfig.class);
  }
}
