/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.testing.junit;

import static java.util.Collections.emptySet;

import io.opentelemetry.instrumentation.testing.LibraryTestRunner;
import java.util.Set;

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
    return new LibraryInstrumentationExtension(emptySet());
  }

  public static Builder<LibraryInstrumentationExtension> builder() {
    return new Builder<>(LibraryInstrumentationExtension::new);
  }

  private LibraryInstrumentationExtension(Set<String> allowedSpanScopes) {
    super(LibraryTestRunner.instance(), allowedSpanScopes);
  }
}
