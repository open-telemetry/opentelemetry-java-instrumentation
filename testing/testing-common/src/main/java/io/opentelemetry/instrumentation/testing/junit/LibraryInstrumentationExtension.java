/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.testing.junit;

import io.opentelemetry.instrumentation.testing.LibraryTestRunner;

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
    return new LibraryInstrumentationExtension(false);
  }

  public static Builder<LibraryInstrumentationExtension> builder() {
    return new Builder<>(LibraryInstrumentationExtension::new);
  }

  private LibraryInstrumentationExtension(boolean useModuleScope) {
    super(LibraryTestRunner.instance(), useModuleScope);
  }
}
