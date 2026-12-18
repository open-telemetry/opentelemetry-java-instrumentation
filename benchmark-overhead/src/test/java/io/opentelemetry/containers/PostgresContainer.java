/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.containers;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.output.Slf4jLogConsumer;
import org.testcontainers.utility.MountableFile;

public class PostgresContainer {

  private static final Logger logger = LoggerFactory.getLogger(PostgresContainer.class);
  public static final String PASSWORD = "petclinic";
  public static final String USERNAME = "petclinic";
  public static final String DATABASE_NAME = "petclinic";
  private static final String NETWORK_ALIAS = "postgres";
  public static final String IMAGE =
      "postgres@sha256:eb63372c1e05c755f55fa30cbd07aecc443676fc6c0fa90b9002d01537841e1a";

  private final Network network;

  public PostgresContainer(Network network) {
    this.network = network;
  }

  public PostgreSQLContainer<?> build() {
    return new PostgreSQLContainer<>(IMAGE)
        .withNetwork(network)
        .withNetworkAliases(NETWORK_ALIAS)
        .withLogConsumer(new Slf4jLogConsumer(logger))
        .withUsername(USERNAME)
        .withPassword(PASSWORD)
        .withDatabaseName(DATABASE_NAME)
        .withCopyFileToContainer(
            MountableFile.forClasspathResource("initDB.sql"),
            "/docker-entrypoint-initdb.d/initDB.sql")
        .withCopyFileToContainer(
            MountableFile.forClasspathResource("populateDB.sql"),
            "/docker-entrypoint-initdb.d/populateDB.sql")
        .withReuse(false);
  }

  public enum Connection implements BenchmarkDependency {
    JDBC(
        "jdbc",
        "SPRING_DATASOURCE_URL",
        "SPRING_DATASOURCE_USERNAME",
        "SPRING_DATASOURCE_PASSWORD"),
    R2DBC("r2dbc", "SPRING_R2DBC_URL", "SPRING_R2DBC_USERNAME", "SPRING_R2DBC_PASSWORD");

    private final Map<String, String> environment;

    Connection(String protocol, String urlKey, String usernameKey, String passwordKey) {
      environment =
          Map.of(
              urlKey, protocol + ":postgresql://" + NETWORK_ALIAS + ":5432/" + DATABASE_NAME,
              usernameKey, USERNAME,
              passwordKey, PASSWORD);
    }

    @Override
    public PostgreSQLContainer<?> build(Network network) {
      return new PostgresContainer(network).build();
    }

    @Override
    public Map<String, String> environment() {
      return environment;
    }
  }
}
