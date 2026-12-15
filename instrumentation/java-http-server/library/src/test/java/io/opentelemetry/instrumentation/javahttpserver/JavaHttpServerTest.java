/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.javahttpserver;

import com.sun.net.httpserver.Filter;
import com.sun.net.httpserver.HttpContext;
import io.opentelemetry.instrumentation.testing.LibraryTestRunner;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpServerTest;
import java.util.List;
import org.junit.jupiter.api.extension.RegisterExtension;

class JavaHttpServerTest extends AbstractJavaHttpServerTest {

  @RegisterExtension
  static final InstrumentationExtension testing =
      createHttpServerExtension(LibraryTestRunner.instance());

  @Override
  protected void configureContexts(List<HttpContext> contexts) {
    Filter filter =
        JavaHttpServerTelemetry.builder(testing.getOpenTelemetry())
            .setRequestHeaders(AbstractHttpServerTest.TEST_HEADERS)
            .setResponseHeaders(AbstractHttpServerTest.TEST_HEADERS)
            .build()
            .createFilter();
    contexts.forEach(ctx -> ctx.getFilters().add(filter));
  }
}
