/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v2_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static java.util.Arrays.asList;
import static java.util.Collections.unmodifiableList;
import static net.bytebuddy.matcher.ElementMatchers.not;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;
import net.bytebuddy.matcher.ElementMatcher;

@AutoService(InstrumentationModule.class)
public class JedisInstrumentationModule extends InstrumentationModule {

  public JedisInstrumentationModule() {
    super("jedis-2.0", "jedis");
  }

  @Override
  public ElementMatcher.Junction<ClassLoader> classLoaderMatcher() {
    // added in 2.0
    return hasClassesNamed("redis.clients.jedis.Response")
        // added in 3.0
        .and(not(hasClassesNamed("redis.clients.jedis.commands.ProtocolCommand")));
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return unmodifiableList(
        asList(
            new JedisConnectionInstrumentation(),
            new JedisServerErrorInstrumentation(),
            new ShardedJedisInstrumentation(),
            new JedisSentinelPoolInstrumentation(),
            new PoolResourceInstrumentation(),
            new JedisInstrumentation(),
            new JedisPipelineInstrumentation(),
            new JedisTransactionInstrumentation()));
  }
}
