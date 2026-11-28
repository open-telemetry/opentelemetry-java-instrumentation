/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.couchbase.v2_0.network;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static java.util.Arrays.asList;
import static java.util.Collections.unmodifiableList;
import static net.bytebuddy.matcher.ElementMatchers.not;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;
import net.bytebuddy.matcher.ElementMatcher;

/**
 * Network capture is isolated from the high-level Couchbase instrumentation so Muzzle can disable
 * it independently when the pre-2.6 core networking classes are not present.
 */
@AutoService(InstrumentationModule.class)
public class Couchbase20NetworkInstrumentationModule extends InstrumentationModule {

  public Couchbase20NetworkInstrumentationModule() {
    super("couchbase-2.0", "couchbase");
  }

  @Override
  public ElementMatcher.Junction<ClassLoader> classLoaderMatcher() {
    // added in 2.6.0 (via com.couchbase.client:core-io 1.6.0)
    return not(hasClassesNamed("com.couchbase.client.core.env.NetworkResolution"));
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return unmodifiableList(
        asList(
            new CouchbaseCoreNetworkInstrumentation(), new Couchbase20NetworkInstrumentation()));
  }
}
