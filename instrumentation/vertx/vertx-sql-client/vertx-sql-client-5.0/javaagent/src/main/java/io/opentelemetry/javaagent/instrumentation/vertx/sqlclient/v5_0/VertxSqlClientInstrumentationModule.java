/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.sqlclient.v5_0;

import static java.util.Arrays.asList;

import com.google.auto.service.AutoService;
import io.opentelemetry.context.Context;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.internal.ExperimentalInstrumentationModule;
import java.util.List;

@AutoService(InstrumentationModule.class)
public class VertxSqlClientInstrumentationModule extends InstrumentationModule
    implements ExperimentalInstrumentationModule {

  public VertxSqlClientInstrumentationModule() {
    super("vertx-sql-client-5.0", "vertx-sql-client", "vertx");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return asList(
        new ClientBuilderInstrumentation(),
        new CommandSchedulerInstrumentation(),
        new ConnectionFactoryInstrumentation(),
        new ConnectionPoolInstrumentation(),
        new DriverInstrumentation(),
        new PoolInstrumentation(),
        new CloseablePoolInstrumentation(),
        new PoolWaiterInstrumentation(),
        new SqlClientBaseInstrumentation(),
        new SqlConnectionBaseInstrumentation(),
        new SqlConnectionPoolInstrumentation(),
        new QueryExecutorInstrumentation(),
        new QueryResultBuilderInstrumentation(),
        new TransactionImplInstrumentation());
  }

  @Override
  public void registerVirtualFields(VirtualFieldRegistration virtualFieldRegistration) {
    // we add the virtual field to CommandBase manually because it is in different package in 5.0
    // and 5.1
    // used in 5.0
    virtualFieldRegistration.register(
        "io.vertx.sqlclient.internal.command.CommandBase", Context.class.getName());
    virtualFieldRegistration.register(
        "io.vertx.sqlclient.internal.Connection", VertxSqlClientState.class.getName());
    // used in 5.1
    virtualFieldRegistration.register(
        "io.vertx.sqlclient.spi.protocol.CommandBase", Context.class.getName());
    virtualFieldRegistration.register(
        "io.vertx.sqlclient.spi.connection.Connection", VertxSqlClientState.class.getName());
  }
}
