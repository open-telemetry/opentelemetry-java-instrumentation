/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.guava.v10_0;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.SettableFuture;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.javaagent.instrumentation.otelannotations.AbstractTraced;
import org.junit.jupiter.api.extension.RegisterExtension;

@SuppressWarnings("deprecation") // testing instrumentation of deprecated class
class ExtensionAnnotationsGuavaWithSpanTest extends BaseGuavaWithSpanTest {

  @RegisterExtension
  static final InstrumentationExtension testing =
      AgentInstrumentationExtension.builder()
          .allowAdditionalSpanScopes(EXTENSION_ANNOTATIONS_SCOPE)
          .build();

  @Override
  protected InstrumentationExtension testing() {
    return testing;
  }

  @Override
  protected AbstractTraced<SettableFuture<String>, ListenableFuture<String>> newTraced() {
    return new Traced();
  }

  static class Traced extends AbstractTraced<SettableFuture<String>, ListenableFuture<String>> {

    @Override
    @io.opentelemetry.extension.annotations.WithSpan
    protected SettableFuture<String> completable() {
      return SettableFuture.create();
    }

    @Override
    @io.opentelemetry.extension.annotations.WithSpan
    protected ListenableFuture<String> alreadySucceeded() {
      return Futures.immediateFuture("Value");
    }

    @Override
    @io.opentelemetry.extension.annotations.WithSpan
    protected ListenableFuture<String> alreadyFailed() {
      return Futures.immediateFailedFuture(FAILURE);
    }
  }
}
