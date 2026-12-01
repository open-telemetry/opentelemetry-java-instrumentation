/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.couchbase.v2_0;

import static io.opentelemetry.javaagent.instrumentation.couchbase.v2_0.VirtualFieldHelper.COUCHBASE_SERVER_TARGET;
import static net.bytebuddy.matcher.ElementMatchers.isConstructor;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import com.couchbase.client.core.ClusterFacade;
import io.opentelemetry.instrumentation.api.incubator.semconv.net.internal.ServerTarget;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

class CouchbaseClusterTargetInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("com.couchbase.client.java.CouchbaseAsyncCluster");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    // The synchronous CouchbaseCluster also funnels through this constructor.
    transformer.applyAdviceToMethod(
        isConstructor()
            .and(
                takesArgument(
                    1,
                    namedOneOf(
                        "com.couchbase.client.java.ConnectionString",
                        "com.couchbase.client.core.utils.ConnectionString"))),
        getClass().getName() + "$ConstructorAdvice");
  }

  @SuppressWarnings("unused")
  public static class ConstructorAdvice {

    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void captureConfiguredTarget(
        @Advice.FieldValue("core") ClusterFacade core,
        // Object is used because the 2.x line moved the connection string type between packages.
        @Advice.Argument(1) Object connectionString) {
      ServerTarget target = CouchbaseConnectionStrings.target(connectionString);
      if (target != null) {
        COUCHBASE_SERVER_TARGET.set(core, target);
      }
    }
  }
}
