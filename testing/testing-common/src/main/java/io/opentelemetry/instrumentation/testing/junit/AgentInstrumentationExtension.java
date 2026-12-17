/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.testing.junit;

import static java.util.Collections.emptySet;

import io.opentelemetry.instrumentation.testing.AgentTestRunner;
import java.util.Set;

/**
 * JUnit 5 extension for writing javaagent instrumentation tests.
 *
 * <p>Example usage:
 *
 * <pre>
 *   class MyAgentInstrumentationTest {
 *     {@literal @}RegisterExtension
 *     static final AgentInstrumentationExtension instrTesting = AgentInstrumentationExtension.create();
 *
 *     {@literal @}Test
 *     void test() {
 *       // test code ...
 *
 *       var spans = instrTesting.spans();
 *       // assertions on collected spans ...
 *     }
 *   }
 * </pre>
 *
 * <p>Note that {@link AgentInstrumentationExtension} will not work by itself, you have to run the
 * tests process with the {@code javaagent-for-testing} javaagent.
 */
public class AgentInstrumentationExtension extends InstrumentationExtension {
  public static AgentInstrumentationExtension create() {
    return new AgentInstrumentationExtension(emptySet());
  }

  public static Builder<AgentInstrumentationExtension> builder() {
    return new Builder<>(AgentInstrumentationExtension::new);
  }

  private AgentInstrumentationExtension(Set<String> allowedSpanScopes) {
    super(AgentTestRunner.instance(), allowedSpanScopes);
  }
}
