/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.testing;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static java.util.Objects.requireNonNull;

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** Expected instrumentation scope names for spans captured by a test fixture. */
public final class SpanScopeExpectation {
  private static final String TEST_SCOPE_NAME = "test";

  private final String moduleScopeName;
  private final Set<String> additionalScopeNames;
  private final Predicate<SpanData> testSpans;

  private SpanScopeExpectation(
      String moduleScopeName, Set<String> additionalScopeNames, Predicate<SpanData> testSpans) {
    this.moduleScopeName = moduleScopeName;
    this.additionalScopeNames = Collections.unmodifiableSet(new HashSet<>(additionalScopeNames));
    this.testSpans = testSpans;
  }

  public static Builder builder() {
    return new Builder();
  }

  void assertScopeNames(List<List<SpanData>> traces) {
    for (List<SpanData> trace : traces) {
      for (SpanData span : trace) {
        String actualScopeName = span.getInstrumentationScopeInfo().getName();
        if (testSpans.test(span)) {
          assertThat(actualScopeName).isEqualTo(TEST_SCOPE_NAME);
        } else if (!additionalScopeNames.contains(actualScopeName)) {
          assertThat(actualScopeName).isEqualTo(moduleScopeName);
        }
      }
    }
  }

  public static final class Builder {
    private final Set<String> additionalScopeNames = new HashSet<>();
    private boolean useModuleScope;
    private Predicate<SpanData> testSpans = unused -> false;

    private Builder() {}

    /** Uses the Gradle-derived instrumentation scope as the default expected scope. */
    @CanIgnoreReturnValue
    public Builder useModuleScope() {
      useModuleScope = true;
      return this;
    }

    /** Allows extra scope names; use span-role assertions to establish ownership. */
    @CanIgnoreReturnValue
    public Builder allowAdditionalSpanScopes(String... scopeNames) {
      for (String scopeName : scopeNames) {
        if (scopeName == null || scopeName.trim().isEmpty()) {
          throw new IllegalArgumentException("Additional span scope names must not be blank");
        }
        if (TEST_SCOPE_NAME.equals(scopeName)) {
          throw new IllegalArgumentException("The test scope must be identified by span role");
        }
        additionalScopeNames.add(scopeName);
      }
      return this;
    }

    /** Expects spans identified by this role predicate to use the {@code test} scope. */
    @CanIgnoreReturnValue
    public Builder useTestScopeForSpans(Predicate<SpanData> testSpans) {
      this.testSpans = requireNonNull(testSpans);
      return this;
    }

    /** Builds an immutable expectation, requiring the Gradle scope property when opted in. */
    public SpanScopeExpectation build() {
      if (!useModuleScope) {
        throw new IllegalStateException("useModuleScope() is required for span scope checks");
      }
      return new SpanScopeExpectation(
          InstrumentationTestRunner.moduleInstrumentationScopeName(),
          additionalScopeNames,
          testSpans);
    }
  }
}
