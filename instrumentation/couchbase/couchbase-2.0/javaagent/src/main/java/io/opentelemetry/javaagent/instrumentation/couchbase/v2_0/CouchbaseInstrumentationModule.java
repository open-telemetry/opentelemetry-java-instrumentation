/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.couchbase.v2_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;
import static java.util.Collections.unmodifiableList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;
import net.bytebuddy.matcher.ElementMatcher;

@AutoService(InstrumentationModule.class)
public class CouchbaseInstrumentationModule extends InstrumentationModule {

  public CouchbaseInstrumentationModule() {
    super("couchbase-2.0", "couchbase");
  }

  @Override
  public boolean isHelperClass(String className) {
    return className.equals("rx.OpenTelemetryTracingUtil");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return unmodifiableList(
        asList(
            new CouchbaseBucketInstrumentation(),
            new CouchbaseClusterInstrumentation(),
            new CouchbaseClusterTargetInstrumentation()));
  }

  @Override
  public List<String> injectedClassNames() {
    return singletonList("rx.OpenTelemetryTracingUtil");
  }

  @Override
  public ElementMatcher.Junction<ClassLoader> classLoaderMatcher() {
    // added in 2.0.0, removed in 3.0.0
    return hasClassesNamed("com.couchbase.client.java.CouchbaseAsyncBucket");
  }
}
