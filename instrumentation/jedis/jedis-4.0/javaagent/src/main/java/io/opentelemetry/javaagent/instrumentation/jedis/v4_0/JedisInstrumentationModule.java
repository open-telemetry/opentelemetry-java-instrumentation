/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v4_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;
import net.bytebuddy.matcher.ElementMatcher;

@AutoService(InstrumentationModule.class)
public class JedisInstrumentationModule extends InstrumentationModule {
  static final String CONNECT_ATTEMPT =
      "io.opentelemetry.javaagent.instrumentation.jedis.v4_0.JedisConnectAttempt";

  public JedisInstrumentationModule() {
    super("jedis-4.0", "jedis");
  }

  @Override
  public ElementMatcher.Junction<ClassLoader> classLoaderMatcher() {
    // added in 4.0
    return hasClassesNamed("redis.clients.jedis.CommandArguments");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return asList(
        new DefaultJedisSocketFactoryInstrumentation(),
        new JedisConnectionInstrumentation(),
        new JedisBuilderInstrumentation(),
        new JedisServerErrorInstrumentation(),
        new JedisConnectionProviderInstrumentation(),
        new JedisSentinelPoolInstrumentation(),
        new JedisInstrumentation(),
        new JedisPipelineInstrumentation(),
        new JedisTransactionInstrumentation());
  }

  @Override
  public List<String> exposedClassNames() {
    return singletonList(CONNECT_ATTEMPT);
  }
}
