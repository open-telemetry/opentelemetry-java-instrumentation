/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.testing.junit;

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import io.opentelemetry.instrumentation.testing.LibraryTestRunner;
import io.opentelemetry.instrumentation.testing.SpanScopeExpectation;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.util.function.Predicate;

/**
 * JUnit 5 extension for writing library instrumentation tests.
 *
 * <p>Example usage:
 *
 * <pre>
 *   class MyLibraryInstrumentationTest {
 *     {@literal @}RegisterExtension
 *     static final LibraryInstrumentationExtension instrTesting = LibraryInstrumentationExtension.create();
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
 */
public class LibraryInstrumentationExtension extends InstrumentationExtension {
  public static LibraryInstrumentationExtension create() {
    return new LibraryInstrumentationExtension();
  }

  public static Builder builder() {
    return new Builder();
  }

  private LibraryInstrumentationExtension() {
    super(LibraryTestRunner.instance());
  }

  private LibraryInstrumentationExtension(SpanScopeExpectation scopeExpectation) {
    super(LibraryTestRunner.instance(), scopeExpectation);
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

    public LibraryInstrumentationExtension build() {
      if (!scopeConfigured) {
        return new LibraryInstrumentationExtension();
      }
      return new LibraryInstrumentationExtension(scopeExpectationBuilder.build());
    }
  }
}
