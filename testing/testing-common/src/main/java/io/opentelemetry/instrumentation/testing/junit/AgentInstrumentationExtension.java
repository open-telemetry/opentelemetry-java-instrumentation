/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.testing.junit;

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import io.opentelemetry.instrumentation.testing.AgentTestRunner;
import io.opentelemetry.instrumentation.testing.SpanScopeExpectation;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.util.function.Predicate;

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
    return new AgentInstrumentationExtension();
  }

  public static Builder builder() {
    return new Builder();
  }

  private AgentInstrumentationExtension() {
    super(AgentTestRunner.instance());
  }

  private AgentInstrumentationExtension(SpanScopeExpectation scopeExpectation) {
    super(AgentTestRunner.instance(), scopeExpectation);
  }

  public static final class Builder {
    private final SpanScopeExpectation.Builder scopeExpectationBuilder =
        SpanScopeExpectation.builder();
    private boolean scopeConfigured;

    private Builder() {}

    @CanIgnoreReturnValue
    public Builder useModuleScope() {
      scopeExpectationBuilder.useModuleScope();
      scopeConfigured = true;
      return this;
    }

    @CanIgnoreReturnValue
    public Builder allowAdditionalSpanScopes(String... scopeNames) {
      scopeExpectationBuilder.allowAdditionalSpanScopes(scopeNames);
      scopeConfigured = true;
      return this;
    }

    @CanIgnoreReturnValue
    public Builder useTestScopeForSpans(Predicate<SpanData> testSpans) {
      scopeExpectationBuilder.useTestScopeForSpans(testSpans);
      scopeConfigured = true;
      return this;
    }

    public AgentInstrumentationExtension build() {
      if (!scopeConfigured) {
        return new AgentInstrumentationExtension();
      }
      return new AgentInstrumentationExtension(scopeExpectationBuilder.build());
    }
  }
}
