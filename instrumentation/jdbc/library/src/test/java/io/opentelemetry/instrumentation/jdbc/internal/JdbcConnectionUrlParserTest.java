/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal;

import static io.opentelemetry.instrumentation.jdbc.internal.JdbcConnectionUrlParser.parse;
import static io.opentelemetry.instrumentation.jdbc.internal.dbinfo.DbInfo.DEFAULT;
import static io.opentelemetry.instrumentation.jdbc.internal.parser.UrlParsingUtils.extractAuthority;
import static io.opentelemetry.instrumentation.jdbc.internal.parser.UrlParsingUtils.hasMultipleTargets;
import static io.opentelemetry.instrumentation.jdbc.internal.parser.UrlParsingUtils.parseServerTargetGroup;
import static io.opentelemetry.instrumentation.jdbc.internal.parser.UrlParsingUtils.sanitizeHostList;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemIncubatingValues.CLICKHOUSE;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemIncubatingValues.DERBY;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemIncubatingValues.HSQLDB;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemIncubatingValues.MARIADB;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemIncubatingValues.MYSQL;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemIncubatingValues.POSTGRESQL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.opentelemetry.instrumentation.api.incubator.semconv.net.internal.ServerTarget;
import io.opentelemetry.instrumentation.jdbc.internal.dbinfo.DbInfo;
import io.opentelemetry.instrumentation.jdbc.internal.parser.ClickhouseUrlParser;
import io.opentelemetry.instrumentation.jdbc.internal.parser.Db2UrlParser;
import io.opentelemetry.instrumentation.jdbc.internal.parser.GenericUrlParser;
import io.opentelemetry.instrumentation.jdbc.internal.parser.InformixDirectUrlParser;
import io.opentelemetry.instrumentation.jdbc.internal.parser.InformixSqliUrlParser;
import io.opentelemetry.instrumentation.jdbc.internal.parser.JdbcUrlParser;
import io.opentelemetry.instrumentation.jdbc.internal.parser.LindormUrlParser;
import io.opentelemetry.instrumentation.jdbc.internal.parser.MysqlUrlParser;
import io.opentelemetry.instrumentation.jdbc.internal.parser.OceanbaseUrlParser;
import io.opentelemetry.instrumentation.jdbc.internal.parser.OracleUrlParser;
import io.opentelemetry.instrumentation.jdbc.internal.parser.ParseContext;
import io.opentelemetry.instrumentation.jdbc.internal.parser.PolardbUrlParser;
import io.opentelemetry.instrumentation.jdbc.internal.parser.PostgresqlUrlParser;
import io.opentelemetry.instrumentation.jdbc.internal.parser.SapUrlParser;
import io.opentelemetry.instrumentation.jdbc.internal.parser.SqliteUrlParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class JdbcConnectionUrlParserTest {

  private static Properties stdProps() {
    Properties prop = new Properties();
    // https://download.oracle.com/otn-pub/jcp/jdbc-4_1-mrel-spec/jdbc4.1-fr-spec.pdf
    prop.setProperty("databaseName", "stdDatabaseName");
    prop.setProperty("dataSourceName", "stdDatasourceName");
    prop.setProperty("description", "Some description");
    prop.setProperty("networkProtocol", "stdProto");
    prop.setProperty("password", "PASSWORD!");
    prop.setProperty("portNumber", "9999");
    prop.setProperty("roleName", "stdRoleName");
    prop.setProperty("serverName", "stdServerName");
    prop.setProperty("user", "stdUserName");
    return prop;
  }

  private static Properties postgresProps(String user, String currentSchema) {
    Properties prop = new Properties();
    prop.setProperty("user", user);
    prop.setProperty("currentSchema", currentSchema);
    return prop;
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "jdbc:", "jdbc::", "bogus:string"})
  void testInvalidUrlReturnsDefault(String url) {
    assertThat(JdbcConnectionUrlParser.parse(url, null)).isEqualTo(DEFAULT);
  }

  @Test
  void testNullUrlReturnsDefault() {
    assertThat(JdbcConnectionUrlParser.parse(null, null)).isEqualTo(DEFAULT);
  }

  @Test
  void testParserExceptionReturnsBestEffortInfo() {
    // Intentionally malformed Oracle URL: missing subtype/connect info, which triggers the
    // Oracle parser's substring-based failure path after it has already applied defaults/props.
    testVerifySystemSubtypeParsingOfUrl(
        arg("jdbc:oracle:")
            .setProperties(stdProps())
            .setSystem("oracle.db")
            .setHost("stdServerName")
            .setPort(9999)
            .setNamespace("stdDatabaseName")
            .build());
  }

  @ParameterizedTest
  @ValueSource(strings = {"jdbc:postgresql://pg.host:5432/db", "jdbc:postgresql://pg.host/db"})
  void singletonUrlOmitsDefaultPortInConfiguredTarget(String url) {
    DbInfo dbInfo = parse(url, null);

    assertThat(dbInfo.getConfiguredServerTarget()).isEqualTo(ServerTarget.create("pg.host", null));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "jdbc:vendor://h1;******@synthetic-one,synthetic-two",
        "jdbc:vendor://h1/db;password=synthetic-secret",
        "jdbc:vendor://alice:123;rest@db.example/orders"
      })
  void unknownDriverSemicolonDoesNotExposeUrlDerivedInfo(String url) {
    DbInfo dbInfo = parse(url, null);
    DbRequest request = DbRequest.create(dbInfo, "SELECT 1", false);
    JdbcAttributesGetter attributesGetter = new JdbcAttributesGetter();

    assertThat(dbInfo.getDbSystemName()).isEqualTo("other_sql");
    assertThat(dbInfo.getDbNamespace()).isNull();
    assertThat(dbInfo.getConfiguredServerTarget()).isNull();
    assertThat(attributesGetter.getDbNamespace(request)).isNull();
    assertThat(attributesGetter.getServerAddress(request)).isNull();
    assertThat(attributesGetter.getServerPort(request)).isNull();
  }

  @Test
  void unknownDriverSemicolonPreservesDataSourceProperties() {
    Properties properties = new Properties();
    properties.setProperty("serverName", "property.host");
    properties.setProperty("portNumber", "5433");
    properties.setProperty("databaseName", "property_db");

    DbInfo dbInfo =
        parse(
            "jdbc:vendor://url.host/url_db;serverName=url.host;portNumber=1234"
                + ";databaseName=url_db",
            properties);

    assertThat(dbInfo.getDbSystemName()).isEqualTo("other_sql");
    assertThat(dbInfo.getDbNamespace()).isEqualTo("property_db");
    assertThat(dbInfo.getConfiguredServerTarget())
        .isEqualTo(ServerTarget.create("property.host", 5433));
  }

  @Test
  void unknownDriverWithoutSemicolonUsesGenericParsing() {
    DbInfo dbInfo = parse("jdbc:vendor://DB.Example:5432/SalesDb", null);

    assertThat(dbInfo.getDbSystemName()).isEqualTo("other_sql");
    assertThat(dbInfo.getDbNamespace()).isEqualTo("SalesDb");
    assertThat(dbInfo.getConfiguredServerTarget())
        .isEqualTo(ServerTarget.create("DB.Example", 5432));
  }

  @Test
  void knownDriverSemicolonUserInfoStillUsesItsParser() {
    DbInfo dbInfo = parse("jdbc:mysql://alice:123;rest@db.example/orders", null);

    assertThat(dbInfo.getDbSystemName()).isEqualTo(MYSQL);
    assertThat(dbInfo.getDbNamespace()).isEqualTo("orders");
    assertThat(dbInfo.getConfiguredServerTarget())
        .isEqualTo(ServerTarget.create("db.example", null));
  }

  @Test
  void commasOutsideAuthorityDoNotMarkSingletonAsMultiTarget() {
    DbInfo dbInfo =
        parse(
            "jdbc:postgresql://pg.host:5432/db@corp.com"
                + "?user=admin@corp.com&currentSchema=test,public",
            null);

    assertThat(dbInfo.getConfiguredServerTarget()).isEqualTo(ServerTarget.create("pg.host", null));
    assertThat(dbInfo.getDbNamespace()).isEqualTo("db@corp.com|test,public");
  }

  @Test
  void commaAfterAtInFinalQueryParameterDoesNotMarkSingletonAsMultiTarget() {
    DbInfo dbInfo = parse("jdbc:postgresql://pg.host:5432/db?password=prefix@domain,suffix", null);

    assertThat(dbInfo.getConfiguredServerTarget()).isEqualTo(ServerTarget.create("pg.host", null));
  }

  @Test
  void commaAfterAtInSqlServerPropertyDoesNotMarkSingletonAsMultiTarget() {
    DbInfo dbInfo = parse("jdbc:sqlserver://ss.host;password=prefix@domain,suffix", null);

    assertThat(dbInfo.getConfiguredServerTarget()).isEqualTo(ServerTarget.create("ss.host", null));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "jdbc:postgresql://h1:5432,unexpected=value/db",
        "jdbc:mariadb:failover://h1:3306,unexpected=value/db",
        "jdbc:unknown://valid.host:1234,evil host:1234/db",
        "jdbc:unknown://address=(host=valid.host)(port=1234),"
            + "address=(host=evil host)(port=1234)/db",
        "jdbc:h2:tcp://h1:8082,h2:8083/db",
        "jdbc:db2://h1:50000,unexpected=value/db",
        "jdbc:jtds:sybase://h1:5000,unexpected=value/db",
        "jdbc:derby://h1:1527,unexpected=value/db",
        "jdbc:sqlserver://h1:1433,unexpected=value/db",
        "jdbc:datadirect:sqlserver://h1:1433,unexpected=value/db",
        "jdbc:hsqldb:hsql://h1:9001,unexpected=value/db",
        "jdbc:sqlserver://;failoverPartner=h2",
        "jdbc:sqlserver://h1;failoverPartner=unexpected=value",
        "jdbc:oracle:thin:@//h1,unexpected=value/service",
        "jdbc:oracle:thin:@ldap://ldap1:389,ldap2:389/cn=oraclecontext",
        "jdbc:oracle:thin:@(description=(address=(host=h1)(port=1521))"
            + "(address=(host=h2)(port=1522)"
      })
  void incompleteMultiTargetIsMarkedWithoutAConfiguredTarget(String url) {
    DbInfo dbInfo = parse(url, null);

    assertThat(dbInfo.getConfiguredServerTarget()).isNull();
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "jdbc:mariadb:failover://h1,h2/db@corp.com|h1,h2|db@corp.com",
        "jdbc:mariadb:failover://h1/db?user=admin%40corp.com&sessionVariables=sql_mode=ANSI,time_zone=UTC"
            + "|h1|db"
      })
  void mariaDbAuthorityBoundariesFollowUrlGrammar(String url, String target, String namespace) {
    DbInfo dbInfo = parse(url, null);
    assertThat(dbInfo.getConfiguredServerTarget()).isEqualTo(ServerTarget.create(target, null));
    assertThat(dbInfo.getDbNamespace()).isEqualTo(namespace);
  }

  @Test
  void atInPostgresQueryDoesNotDisableConfiguredTargetParsing() {
    DbInfo dbInfo =
        parse(
            "jdbc:postgresql://pg.host1:5432,pg.host2:5433/pgdb@corp.com"
                + "?user=admin@corp.com&currentSchema=test,public",
            null);
    assertThat(dbInfo.getConfiguredServerTarget())
        .isEqualTo(ServerTarget.create("pg.host1:5432,pg.host2:5433", null));
    assertThat(dbInfo.getDbNamespace()).isEqualTo("pgdb@corp.com|test,public");
  }

  @Test
  void atInPostgresQueryWithoutDatabaseDoesNotDisableConfiguredTargetParsing() {
    DbInfo dbInfo =
        parse("jdbc:postgresql://h1:5432,h2:5432?options=email=user@example.com,mode=strict", null);

    assertThat(dbInfo.getConfiguredServerTarget()).isEqualTo(ServerTarget.create("h1,h2", null));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "&serverSslCert=/etc/ssl/ca.pem",
        "&sessionVariables=sql_mode=ANSI,time_zone=UTC",
        "&sessionVariables=email='user%40example.com',sql_mode=ANSI"
      })
  void encodedAtInMariaDbQueryPreservesConfiguredTargetParsing(String trailingParameters) {
    String url =
        "jdbc:mariadb:failover://h1:3306,h2:3306/db?user="
            + "admin"
            + "%40"
            + "corp.com"
            + trailingParameters;

    DbInfo dbInfo = parse(url, null);

    assertThat(dbInfo.getConfiguredServerTarget()).isEqualTo(ServerTarget.create("h1,h2", null));
    assertThat(dbInfo.getDbNamespace()).isEqualTo("db");
  }

  @Test
  void hostSpecificPropertiesAreExcludedFromConfiguredTargets() {
    assertThat(
            sanitizeHostList(
                "address=(host=h1)(port=3306)(trustCertificateKeyStorePassword=secret),"
                    + "address=(host=h2)(port=3307)(customProperty=value)"))
        .isEqualTo("address=(host=h1)(port=3306),address=(host=h2)(port=3307)");
  }

  @Test
  void malformedHostEntriesAreExcludedFromConfiguredTargets() {
    assertThat(sanitizeHostList("h1:3306,unexpected=value")).isNull();
    assertThat(sanitizeHostList("address=(host=h1),address=(host=unexpected=value)")).isNull();
    assertThat(sanitizeHostList("h1:5432,:5433")).isNull();
    assertThat(sanitizeHostList("not:an:address,h2")).isNull();
    assertThat(sanitizeHostList("address=(host=h1)(host=h2),address=(host=h3)")).isNull();
    assertThat(sanitizeHostList("address=(host=h1)(port=secret),address=(host=h2)(port=3306)"))
        .isNull();
    assertThat(
            sanitizeHostList(
                "address=(host=h1)(port=3306)(port=3307),address=(host=h2)(port=3306)"))
        .isNull();
  }

  @Test
  void ipv6ZoneIdentifiersArePreservedInConfiguredTargets() {
    assertThat(sanitizeHostList("fe80::1%eth0,fe80::2%eth1"))
        .isEqualTo("fe80::1%eth0,fe80::2%eth1");
  }

  @Test
  void encodedAtInMariaDbQueryWithoutDatabasePreservesConfiguredTargetParsing() {
    DbInfo dbInfo =
        parse(
            "jdbc:mariadb:failover://h1,h2"
                + "?sessionVariables=email='user%40example.com',sql_mode=ANSI",
            null);

    assertThat(dbInfo.getConfiguredServerTarget()).isEqualTo(ServerTarget.create("h1,h2", null));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "jdbc:mariadb:failover://h1" + "?sessionVariables=email='user%40example.com',sql_mode=ANSI",
        "jdbc:mariadb:failover://address=(host=h1)"
            + "?sessionVariables=email='user%40example.com',sql_mode=ANSI"
      })
  void encodedAtInMariaDbSingletonQueryPreservesOrdinaryParsing(String url) {
    DbInfo dbInfo = parse(url, null);

    assertThat(dbInfo.getConfiguredServerTarget()).isEqualTo(ServerTarget.create("h1", null));
  }

  @Test
  void encodedAtInMariaDbAddressBlockQueryWithoutDatabasePreservesConfiguredTargetParsing() {
    DbInfo dbInfo =
        parse(
            "jdbc:mariadb:failover://address=(host=h1),address=(host=h2)"
                + "?sessionVariables=email='user%40example.com',sql_mode=ANSI",
            null);

    assertThat(dbInfo.getConfiguredServerTarget()).isEqualTo(ServerTarget.create("h1,h2", null));
  }

  private static Stream<Arguments> mySqlArguments() {
    return argsWithDefaultPort(
        3306,
        // https://dev.mysql.com/doc/connector-j/8.0/en/connector-j-reference-jdbc-url-format.html
        // https://dev.mysql.com/doc/connector-j/8.0/en/connector-j-reference-configuration-properties.html
        arg("jdbc:mysql:///")
            .setSystem(MYSQL)
            .setHost("localhost")
            .setPort(3306)
            .setNoConfiguredTarget()
            .build(),
        arg("jdbc:mysql:///")
            .setProperties(stdProps())
            .setSystem(MYSQL)
            .setHost("stdServerName")
            .setPort(9999)
            .setNamespace("stdDatabaseName")
            .build(),
        arg("jdbc:mysql://my.host").setSystem(MYSQL).setHost("my.host").setPort(3306).build(),
        arg("jdbc:mysql://my.host?user=myuser&password=PW")
            .setSystem(MYSQL)
            .setHost("my.host")
            .setPort(3306)
            .build(),
        arg("jdbc:mysql://my.host:22/mydb?user=myuser&password=PW")
            .setSystem(MYSQL)
            .setHost("my.host")
            .setPort(22)
            .setNamespace("mydb")
            .build(),
        arg("jdbc:mysql://127.0.0.1:22/mydb?user=myuser&password=PW")
            .setProperties(stdProps())
            .setSystem(MYSQL)
            .setHost("127.0.0.1")
            .setPort(22)
            .setNamespace("mydb")
            .build(),
        arg("jdbc:mysql://myuser:password@my.host:22/mydb")
            .setSystem(MYSQL)
            .setHost("my.host")
            .setPort(22)
            .setNamespace("mydb")
            .build(),
        arg("jdbc:mysql:aurora://mdb.host/mdbdb")
            .setSystem(MYSQL)
            .setHost("mdb.host")
            .setPort(3306)
            .setNamespace("mdbdb")
            .build(),
        arg("jdbc:mysql:failover://localhost/mdbdb?autoReconnect=true")
            .setSystem(MYSQL)
            .setHost("localhost")
            .setPort(3306)
            .setNamespace("mdbdb")
            .build(),
        arg("jdbc:mysql:failover://localhost:1234?autoReconnect=true")
            .setSystem(MYSQL)
            .setHost("localhost")
            .setPort(1234)
            .build(),
        arg("jdbc:mysql:failover://my.host?user=domain:user")
            .setSystem(MYSQL)
            .setHost("my.host")
            .setPort(3306)
            .build(),
        arg("jdbc:mysql:loadbalance://127.0.0.1,127.0.0.1:3306/mdbdb?user=mdbuser&password=PW")
            .setSystem(MYSQL)
            .setHost("127.0.0.1")
            .setPort(3306)
            .setNamespace("mdbdb")
            .setServerAddressGroup("127.0.0.1,127.0.0.1")
            .build(),
        arg("jdbc:mysql:replication://address=(HOST=127.0.0.1)(port=33)(user=mdbuser)(password=PW),address=(host=mdb.host)(port=3306)(user=otheruser)(password=PW)/mdbdb?user=wrong&password=PW")
            .setSystem(MYSQL)
            .setHost("127.0.0.1")
            .setPort(33)
            .setNamespace("mdbdb")
            .setServerAddressGroup("127.0.0.1:33,mdb.host:3306")
            .build(),
        arg("jdbc:mysql:replication://address=(HOST=mdb.host),address=(host=anotherhost)(port=3306)(user=wrong)(password=PW)/mdbdb?user=mdbuser&password=PW")
            .setSystem(MYSQL)
            .setHost("mdb.host")
            .setPort(3306)
            .setNamespace("mdbdb")
            .setServerAddressGroup("mdb.host,anotherhost")
            .build(),
        arg("jdbc:mysql:replication://address=(host=::1)(port=33)/mydb")
            .setSystem(MYSQL)
            .setHost("::1")
            .setPort(33)
            .setNamespace("mydb")
            .build(),
        arg("jdbc:mysql://address=(host=mdb.host)(port=33)/mdbdb")
            .setSystem(MYSQL)
            .setHost("mdb.host")
            .setPort(33)
            .setNamespace("mdbdb")
            .build(),
        arg("jdbc:mysql://address=(host=mdb.host)(port=33)/mdb%2ddb")
            .setSystem(MYSQL)
            .setHost("mdb.host")
            .setPort(33)
            .setNamespace("mdb-db")
            .build(),
        arg("jdbc:mysql://address=(host=mdb.host)/mdbdb?password=(port=33)")
            .setSystem(MYSQL)
            .setHost("mdb.host")
            .setPort(3306)
            .setNamespace("mdbdb")
            .build(),
        arg("jdbc:mysql:replication://address=(host=mdb.host)/mdbdb?password=(port=33)")
            .setSystem(MYSQL)
            .setHost("mdb.host")
            .setPort(3306)
            .setNamespace("mdbdb")
            .build(),
        arg("jdbc:mysql://address=(host=mdb.host)(port=33),address=(host=mdb.host2)(port=3306)/mdbdb")
            .setSystem(MYSQL)
            .setHost("mdb.host")
            .setPort(33)
            .setNamespace("mdbdb")
            .setServerAddressGroup("mdb.host:33,mdb.host2:3306")
            .build(),
        arg("jdbc:mysql:loadbalance://localhost")
            .setSystem(MYSQL)
            .setHost("localhost")
            .setPort(3306)
            .build(),
        arg("jdbc:mysql:loadbalance://host:3306") // with port but no slash
            .setSystem(MYSQL)
            .setHost("host")
            .setPort(3306)
            .build(),
        arg("jdbc:mysql:failover://[::1]:3306") // IPv6 without slash
            .setSystem(MYSQL)
            .setHost("::1")
            .setPort(3306)
            .build(),
        // literal IPv6 address: server.address holds the address without the URL brackets
        arg("jdbc:mysql://[::1]:3306/mydb")
            .setSystem(MYSQL)
            .setHost("::1")
            .setPort(3306)
            .setNamespace("mydb")
            .build(),
        arg("jdbc:mysql:host:3306").setSystem(MYSQL).setHost("host").setPort(3306).build(),
        arg("jdbc:mysql:HOST:3306/SalesDb")
            .setSystem(MYSQL)
            .setHost("HOST")
            .setPort(3306)
            .setNamespace("SalesDb")
            .build(),
        arg("jdbc:mysql:host").setSystem(MYSQL).setHost("host").setPort(3306).build(),
        arg("jdbc:mysql:my.host:1234?user=myuser&password=PW")
            .setSystem(MYSQL)
            .setHost("my.host")
            .setPort(1234)
            .build(),
        arg("jdbc:mysql:my.host?user=myuser&password=PW")
            .setSystem(MYSQL)
            .setHost("my.host")
            .setPort(3306)
            .build(),
        arg("jdbc:mysql:my.host?socket=/tmp/mysql.sock")
            .setSystem(MYSQL)
            .setHost("my.host")
            .setPort(3306)
            .build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("mySqlArguments")
  void testMySqlParsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  @ParameterizedTest
  @MethodSource("mySqlAndMariaDbConfiguredTargetCases")
  void mySqlAndMariaDbConfiguredTargets(
      String url, String address, Integer port, String namespace, boolean withProperties) {
    assertThat(parse(url, withProperties ? stdProps() : null))
        .isEqualTo(
            DbInfo.builder()
                .dbSystemName(url.startsWith("jdbc:mysql:") ? MYSQL : MARIADB)
                .configuredServerTarget(address == null ? null : ServerTarget.create(address, port))
                .dbNamespace(namespace)
                .build());
  }

  private static Stream<Arguments> mySqlAndMariaDbConfiguredTargetCases() {
    return Stream.of(
        argumentSet(
            "MySQL single-host user info preserves the configured endpoint",
            "jdbc:mysql://(user):example@h1:1111/db",
            "h1",
            1111,
            "db",
            false),
        argumentSet(
            "MySQL shared user info preserves the complete host group",
            "jdbc:mysql://(user):example@h1:1111,h2:2222/db",
            "h1:1111,h2:2222",
            null,
            "db",
            false),
        argumentSet(
            "MySQL alternate user-info syntax preserves a single endpoint",
            "jdbc:mysql://us(er):ex(ample)@h1:1111/db",
            "h1",
            1111,
            "db",
            false),
        argumentSet(
            "MySQL ambiguous multi-host user info omits the configured target",
            "jdbc:mysql://user:ex(am,ple@h1:1111,h2:2222/db",
            null,
            null,
            "db",
            false),
        argumentSet(
            "MySQL replication subtype preserves the encoded database path",
            "jdbc:mysql:replication://address=(host=h1)/db%2bname",
            "h1",
            null,
            "db%2bname",
            false),
        argumentSet(
            "MySQL invalid database path preserves the address properties",
            "jdbc:mysql://address=(host=h1)(port=1111)/db name",
            "h1",
            1111,
            null,
            false),
        argumentSet(
            "MySQL ignores unrelated address properties",
            "jdbc:mysql://(host=mdb.host,port=33,key1=value1)/mdbdb",
            "mdb.host",
            33,
            "mdbdb",
            false),
        argumentSet(
            "MySQL decodes the database path without a subtype",
            "jdbc:mysql://(port=33,host=mdb.host)/mdb%2ddb",
            "mdb.host",
            33,
            "mdb-db",
            false),
        argumentSet(
            "MySQL query values do not become address properties",
            "jdbc:mysql://(host=mdb.host)/mdbdb?password=(port=33)",
            "mdb.host",
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL an unparseable database path does not discard per-host address properties",
            "jdbc:mysql://(host=mdb.host,user=mdbuser,password=PW)",
            "mdb.host",
            null,
            null,
            false),
        argumentSet(
            "MySQL per-host properties do not change the configured endpoint",
            "jdbc:mysql://(host=mdb.host,password=P,W)/mdbdb",
            "mdb.host",
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL duplicate decoded host keys invalidate the target",
            "jdbc:mysql://(host=mdb.host,%68ost=mdb.host2,port=33)/mdbdb",
            null,
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL case-insensitive duplicate host keys invalidate the target",
            "jdbc:mysql://(Host=mdb.host,host=mdb.host2)/mdbdb",
            null,
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL rejects trailing whitespace in a decoded host",
            "jdbc:mysql://(host=mdb.host%20)/mdbdb",
            null,
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL load balancing rejects trailing whitespace in a decoded host",
            "jdbc:mysql:loadbalance://(host=mdb.host%20,port=33)/mdbdb",
            null,
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL rejects leading whitespace in a decoded host",
            "jdbc:mysql://(host=%09mdb.host)/mdbdb",
            null,
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL tolerates a trailing address-property separator",
            "jdbc:mysql://(host=mdb.host,)/mdbdb",
            "mdb.host",
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL decodes host and port property values",
            "jdbc:mysql://(host=mdb%2ehost,port=%333)/mdbdb",
            "mdb.host",
            33,
            "mdbdb",
            false),
        argumentSet(
            "MySQL decoded parentheses invalidate the host instead of creating port properties",
            "jdbc:mysql://(host=mdb.host%29%28port%3d1)/mdbdb",
            null,
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL tolerates whitespace between address groups",
            "jdbc:mysql://(host=mdb.host,port=33), (host=mdb.host2,port=3306)/mdbdb",
            "mdb.host:33,mdb.host2:3306",
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL an incomplete address group invalidates the entire target",
            "jdbc:mysql://mdb.host,mdb.host2,(host=mdb.host3/mdbdb",
            null,
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL an out-of-range port invalidates the target",
            "jdbc:mysql://(host=mdb.host,port=65536)/mdbdb",
            null,
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL decoded bracketed IPv6 is stored without brackets",
            "jdbc:mysql://(host=%5B::1%5D,port=33)/mdbdb",
            "::1",
            33,
            "mdbdb",
            false),
        argumentSet(
            "MySQL scoped IPv6 is not a configured target",
            "jdbc:mysql://(host=fe80::1%25eth0,port=33)/mdbdb",
            null,
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL unrelated per-host properties preserve the target",
            "jdbc:mysql://(host=mdb.host,port=33,password=(pw))/mdbdb",
            "mdb.host",
            33,
            "mdbdb",
            false),
        argumentSet(
            "MySQL nested host parentheses invalidate the target",
            "jdbc:mysql://(host=(mdb.host),port=33)/mdbdb",
            null,
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL parentheses in a property key invalidate the target",
            "jdbc:mysql://(host=mdb.host,(port)=33)/mdbdb",
            null,
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL a fragment delimiter in the authority prevents database extraction",
            "jdbc:mysql://(host=mdb.host,foo=x#y,port=33)/mdbdb",
            null,
            null,
            null,
            false),
        argumentSet(
            "MySQL user-info delimiter inside properties invalidates the target",
            "jdbc:mysql://(host=mdb.host,foo=x@y,port=33)/mdbdb",
            null,
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL encoded case-insensitive duplicate host keys invalidate the target",
            "jdbc:mysql://(%48ost=mdb.host,host=mdb.host2)/mdbdb",
            null,
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL unsupported property-key characters invalidate the target",
            "jdbc:mysql://(host=mdb.host,$x=y)/mdbdb",
            null,
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL Unicode whitespace in a property key invalidates the target",
            "jdbc:mysql://(host=mdb.host,\u2003x=y)/mdbdb",
            null,
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL percent-decoded property keys are case insensitive",
            "jdbc:mysql://(%48ost=mdb.host,port=33)/mdbdb",
            "mdb.host",
            33,
            "mdbdb",
            false),
        argumentSet(
            "MySQL a duplicate port key without an equals sign invalidates the target",
            "jdbc:mysql://(host=mdb.host,port=33,port)/mdbdb",
            null,
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL an empty port leaves the configured port unspecified",
            "jdbc:mysql://(host=mdb.host,port=)/mdbdb",
            "mdb.host",
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL a later address group without a host invalidates the target",
            "jdbc:mysql://(host=mdb.host,port=33),(port=3306)/mdbdb",
            null,
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL address-property groups retain all endpoints",
            "jdbc:mysql://(host=mdb.host,port=33),(host=mdb.host2,port=3306)/mdbdb",
            "mdb.host:33,mdb.host2:3306",
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL simple hosts and property groups share one target",
            "jdbc:mysql://mdb.host:33,(host=mdb.host2,port=3306,key2=value2)/mdbdb",
            "mdb.host:33,mdb.host2:3306",
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL load balancing accepts address-property groups",
            "jdbc:mysql:loadbalance://(host=mdb.host,port=33)/mdbdb",
            "mdb.host",
            33,
            "mdbdb",
            false),
        argumentSet(
            "MySQL replication ignores unrelated per-host properties when resolving endpoints",
            "jdbc:mysql:replication://(host=mdb.host),(host=anotherhost,user=wrong,password=PW)/mdbdb",
            "mdb.host,anotherhost",
            null,
            "mdbdb",
            false),
        argumentSet(
            "MySQL mixed address syntaxes use default ports for missing ports",
            "jdbc:mysql://h1:1111,(host=h2),address=(host=::1)(port=2222)/db",
            "h1:1111,h2:3306,[::1]:2222",
            null,
            "db",
            false),
        argumentSet(
            "MySQL load balancing supports mixed address syntaxes",
            "jdbc:mysql:loadbalance://h1:1111,(host=h2),address=(host=::1)(port=2222)/db",
            "h1:1111,h2:3306,[::1]:2222",
            null,
            "db",
            false),
        argumentSet(
            "MySQL replication supports mixed address syntaxes",
            "jdbc:mysql:replication://h1:1111,(host=h2),address=(host=::1)(port=2222)/db",
            "h1:1111,h2:3306,[::1]:2222",
            null,
            "db",
            false),
        argumentSet(
            "MySQL an address-form group without a host invalidates mixed targets",
            "jdbc:mysql://(host=h1,port=1111),address=(port=2222)/db",
            null,
            null,
            "db",
            false),
        argumentSet(
            "MySQL load balancing rejects an address-form group without a host",
            "jdbc:mysql:loadbalance://(host=h1,port=1111),address=(port=2222)/db",
            null,
            null,
            "db",
            false),
        argumentSet(
            "MySQL replication rejects an address-form group without a host",
            "jdbc:mysql:replication://(host=h1,port=1111),address=(port=2222)/db",
            null,
            null,
            "db",
            false),
        argumentSet(
            "MySQL database decoding preserves literal plus and ignores query host text",
            "jdbc:mysql://(host=h1,port=1111)/db+name%2Bextra%2fpart?other=(host=wrong,port=2222)",
            "h1",
            1111,
            "db+name+extra/part",
            false),
        argumentSet(
            "MySQL explicit host properties override query and DataSource values",
            "jdbc:mysql://(host=h1,port=1111)/db?serverName=wrong&portNumber=2222",
            "h1",
            1111,
            "db",
            true),
        argumentSet(
            "MySQL a missing host-property port uses the query override",
            "jdbc:mysql://(host=h1)/db?portNumber=2222",
            "h1",
            2222,
            "db",
            true),
        argumentSet(
            "MySQL session-variable punctuation is not part of the authority",
            "jdbc:mysql://(host=h1,port=1111)?sessionVariables=email='user%40example.com',sql_mode=ANSI",
            "h1",
            1111,
            null,
            false),
        argumentSet(
            "MySQL a second leading slash remains in the database name",
            "jdbc:mysql://(host=h1,port=1111)//db",
            "h1",
            1111,
            "/db",
            false),
        argumentSet(
            "MySQL truncates endpoints but retains non-default port formatting",
            "jdbc:mysql://h1,h2,h3,h4,h5,(host=h6,port=1111)/db",
            "h1:3306,h2:3306,h3:3306,h4:3306,h5:3306",
            null,
            "db",
            false),
        argumentSet(
            "MySQL validates later endpoints even beyond the endpoint cap",
            "jdbc:mysql://h1,h2,h3,h4,h5,(host=h6,port=65536)/db",
            null,
            null,
            "db",
            false),
        argumentSet(
            "MySQL invalid database path does not discard a valid target",
            "jdbc:mysql://(host=h1,port=1111)/db name",
            "h1",
            1111,
            null,
            false),
        argumentSet(
            "MySQL replication does not decode the database path",
            "jdbc:mysql:replication://(host=h1,port=1111)/db%2bname",
            "h1",
            1111,
            "db%2bname",
            false),
        argumentSet(
            "MySQL query properties override a simple URL host and DataSource values",
            "jdbc:mysql://h1:1111/db?serverName=h2&portNumber=2222",
            "h2",
            2222,
            "db",
            true),
        argumentSet(
            "MySQL query properties override a user-info URL host",
            "jdbc:mysql://(user):example@h1:1111/db?serverName=h2&portNumber=2222",
            "h2",
            2222,
            "db",
            true),
        argumentSet(
            "MySQL query properties override an alternate user-info URL host",
            "jdbc:mysql://address=(user):example@h1:1111/db?serverName=h2&portNumber=2222",
            "h2",
            2222,
            "db",
            true),
        argumentSet(
            "MySQL query properties override a simple address-like host",
            "jdbc:mysql://address=example@h1:1111/db?serverName=h2&portNumber=2222",
            "h2",
            2222,
            "db",
            true),
        argumentSet(
            "MySQL address-form host properties override query and DataSource values",
            "jdbc:mysql://address=(host=h1)(port=1111)/db?serverName=h2&portNumber=2222",
            "h1",
            1111,
            "db",
            true),
        argumentSet(
            "MariaDB single-host user info preserves the configured endpoint",
            "jdbc:mariadb://us(er):ex(ample)@h1:1111/db",
            "h1",
            1111,
            "db",
            false),
        argumentSet(
            "MariaDB ambiguous multi-host user info omits the configured target",
            "jdbc:mariadb://user:ex(am,ple@h1:1111,h2:2222/db",
            null,
            null,
            "db",
            false),
        argumentSet(
            "MariaDB alternate user-info syntax preserves a single endpoint",
            "jdbc:mariadb://(user):example@h1:1111/db",
            "h1",
            1111,
            "db",
            false),
        argumentSet(
            "MariaDB shared user info preserves the complete host group",
            "jdbc:mariadb://(user):example@h1:1111,h2:2222/db",
            "h1:1111,h2:2222",
            null,
            "db",
            false),
        argumentSet(
            "MariaDB invalid database path preserves address-form host properties",
            "jdbc:mariadb://address=(host=h1)(port=1111)/db name",
            "h1",
            1111,
            null,
            false),
        argumentSet(
            "MariaDB replication preserves the encoded database path",
            "jdbc:mariadb:replication://address=(host=h1)/db%2bname",
            "h1",
            null,
            "db%2bname",
            false),
        argumentSet(
            "MariaDB does not accept MySQL comma-separated host properties",
            "jdbc:mariadb://(host=h1,port=1111)/db",
            null,
            null,
            "db",
            false),
        argumentSet(
            "MariaDB load balancing does not accept MySQL host-property syntax",
            "jdbc:mariadb:loadbalance://(host=h1,port=1111)/db",
            null,
            null,
            "db",
            false),
        argumentSet(
            "MariaDB replication does not accept MySQL host-property syntax",
            "jdbc:mariadb:replication://(host=h1,port=1111)/db",
            null,
            null,
            "db",
            false),
        argumentSet(
            "MariaDB query properties override a simple URL host and DataSource values",
            "jdbc:mariadb://h1:1111/db?serverName=h2&portNumber=2222",
            "h2",
            2222,
            "db",
            true),
        argumentSet(
            "MariaDB preserves host and database case",
            "jdbc:mariadb://HOST/SalesDb",
            "HOST",
            null,
            "SalesDb",
            false),
        argumentSet(
            "MariaDB query properties override a user-info URL host",
            "jdbc:mariadb://(user):example@h1:1111/db?serverName=h2&portNumber=2222",
            "h2",
            2222,
            "db",
            true),
        argumentSet(
            "MariaDB query properties override an alternate user-info URL host",
            "jdbc:mariadb://address=(user):example@h1:1111/db?serverName=h2&portNumber=2222",
            "h2",
            2222,
            "db",
            true),
        argumentSet(
            "MariaDB query properties override a simple address-like host",
            "jdbc:mariadb://address=example@h1:1111/db?serverName=h2&portNumber=2222",
            "h2",
            2222,
            "db",
            true),
        argumentSet(
            "MariaDB address-form host properties override query and DataSource values",
            "jdbc:mariadb://address=(host=h1)(port=1111)/db?serverName=h2&portNumber=2222",
            "h1",
            1111,
            "db",
            true));
  }

  private static Stream<Arguments> clickHouseArguments() {
    return args(
        // https://clickhouse.com/docs/integrations/language-clients/java/jdbc#configuration
        arg("jdbc:clickhouse:http://localhost:8123/mydb")
            .setSystem(CLICKHOUSE)
            .setHost("localhost")
            .setPort(8123)
            .setNamespace("mydb")
            .build(),
        arg("jdbc:clickhouse:https://localhost:8443?ssl=true")
            .setSystem(CLICKHOUSE)
            .setHost("localhost")
            .setPort(8443)
            .build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("clickHouseArguments")
  void testClickHouseParsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  private static Stream<Arguments> postgresArguments() {
    Properties namespaceProperties = postgresProps("pguser", "propertyschema");
    namespaceProperties.setProperty("databaseName", "propertydb");

    return argsWithDefaultPort(
        5432,
        // https://jdbc.postgresql.org/documentation/94/connect.html
        arg("jdbc:postgresql:///")
            .setSystem(POSTGRESQL)
            .setHost("localhost")
            .setPort(5432)
            .setNoConfiguredTarget()
            .build(),
        arg("jdbc:postgresql:///")
            .setProperties(stdProps())
            .setSystem(POSTGRESQL)
            .setHost("stdServerName")
            .setPort(9999)
            .setNamespace("stdDatabaseName|stdUserName")
            .build(),
        arg("jdbc:postgresql://pg.host")
            .setSystem(POSTGRESQL)
            .setHost("pg.host")
            .setPort(5432)
            .build(),
        arg("jdbc:postgresql://pg.host:11/SalesDb?user=AppUser&password=PW")
            .setSystem(POSTGRESQL)
            .setHost("pg.host")
            .setPort(11)
            .setNamespace("SalesDb|AppUser")
            .build(),
        arg("jdbc:postgresql://AppUser:password@pg.host/SalesDb")
            .setSystem(POSTGRESQL)
            .setHost("pg.host")
            .setPort(5432)
            .setNamespace("SalesDb|AppUser")
            .build(),
        arg("jdbc:postgresql://pg.host:11/pgdb?user=pguser&password=PW")
            .setProperties(stdProps())
            .setSystem(POSTGRESQL)
            .setHost("pg.host")
            .setPort(11)
            .setNamespace("pgdb|pguser")
            .build(),
        // currentSchema param takes precedence over user for namespace
        arg("jdbc:postgresql://pg.host:11/pgdb?user=pguser&currentSchema=myschema")
            .setSystem("postgresql")
            .setHost("pg.host")
            .setPort(11)
            .setNamespace("pgdb|myschema")
            .build(),
        // currentSchema without user
        arg("jdbc:postgresql://pg.host/pgdb?currentSchema=myschema")
            .setSystem("postgresql")
            .setHost("pg.host")
            .setPort(5432)
            .setNamespace("pgdb|myschema")
            .build(),
        // currentSchema from connection properties is used when the URL does not specify it
        arg("jdbc:postgresql://pg.host/pgdb")
            .setProperties(postgresProps("pguser", "propertyschema"))
            .setSystem("postgresql")
            .setHost("pg.host")
            .setPort(5432)
            .setNamespace("pgdb|propertyschema")
            .build(),
        arg("jdbc:postgresql://PG.Host/Sales%44b?CURRENTSCHEMA=Ignored&currentSchema=%52eporting")
            .setProperties(namespaceProperties)
            .setSystem(POSTGRESQL)
            .setHost("PG.Host")
            .setPort(5432)
            .setNamespace("SalesDb|Reporting")
            .build(),
        // database only, no schema or user — namespace falls back to database name
        arg("jdbc:postgresql://pg.host/pgdb")
            .setSystem("postgresql")
            .setHost("pg.host")
            .setPort(5432)
            .setNamespace("pgdb")
            .build(),
        arg("jdbc:postgresql://pg.host/SalesDb?USER=Ignored&CURRENTSCHEMA=Ignored")
            .setSystem(POSTGRESQL)
            .setHost("pg.host")
            .setPort(5432)
            .setNamespace("SalesDb")
            .build(),
        arg("jdbc:postgresql://PG.Host:6543/SalesDb"
                + "?serverName=Ignored&PORTNUMBER=1&databaseName=Ignored&%75ser=Ignored&user=AppUser")
            .setSystem(POSTGRESQL)
            .setHost("PG.Host")
            .setPort(6543)
            .setNamespace("SalesDb|AppUser")
            .build(),
        // literal IPv6 address: server.address holds the address without the URL brackets
        arg("jdbc:postgresql://[2001:db8::1]:5432/pgdb")
            .setSystem(POSTGRESQL)
            .setHost("2001:db8::1")
            .setPort(5432)
            .setNamespace("pgdb")
            .build(),
        arg("jdbc:postgresql://[2001:db8::1]/pgdb")
            .setSystem(POSTGRESQL)
            .setHost("2001:db8::1")
            .setPort(5432)
            .setNamespace("pgdb")
            .build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("postgresArguments")
  void testPostgresParsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  @Test
  void dispatchesMixedCaseJdbcPrefixAndType() {
    assertThat(parse("JdBc:PostgreSQL://PG.Host/SalesDb", null))
        .isEqualTo(parse("jdbc:postgresql://PG.Host/SalesDb", null));
  }

  private static Stream<Arguments> mariaDbArguments() {
    return argsWithDefaultPort(
        3306,
        // https://mariadb.com/kb/en/library/about-mariadb-connector-j/#connection-strings
        arg("jdbc:mariadb:127.0.0.1:33/mdbdb")
            .setSystem(MARIADB)
            .setHost("127.0.0.1")
            .setPort(33)
            .setNamespace("mdbdb")
            .build(),
        arg("jdbc:mariadb:localhost/mdbdb")
            .setSystem(MARIADB)
            .setHost("localhost")
            .setPort(3306)
            .setNamespace("mdbdb")
            .build(),
        arg("jdbc:mariadb:localhost/mdbdb?user=mdbuser&password=PW")
            .setProperties(stdProps())
            .setSystem(MARIADB)
            .setHost("localhost")
            .setPort(9999)
            .setNamespace("mdbdb")
            .build(),
        arg("jdbc:mariadb:localhost:33/mdbdb")
            .setProperties(stdProps())
            .setSystem(MARIADB)
            .setHost("localhost")
            .setPort(33)
            .setNamespace("mdbdb")
            .build(),
        arg("jdbc:mariadb://mdb.host:33/mdbdb?user=mdbuser&password=PW")
            .setSystem(MARIADB)
            .setHost("mdb.host")
            .setPort(33)
            .setNamespace("mdbdb")
            .build(),
        arg("jdbc:mariadb:aurora://mdb.host/mdbdb")
            .setSystem(MARIADB)
            .setHost("mdb.host")
            .setPort(3306)
            .setNamespace("mdbdb")
            .build(),
        arg("jdbc:mariadb:failover://mdb.host1:33,mdb.host/mdbdb?characterEncoding=utf8")
            .setSystem(MARIADB)
            .setHost("mdb.host1")
            .setPort(33)
            .setNamespace("mdbdb")
            .setServerAddressGroup("mdb.host1:33,mdb.host:3306")
            .build(),
        arg("jdbc:mariadb:sequential://mdb.host1,mdb.host2:33/mdbdb")
            .setSystem(MARIADB)
            .setHost("mdb.host1")
            .setPort(3306)
            .setNamespace("mdbdb")
            .setServerAddressGroup("mdb.host1:3306,mdb.host2:33")
            .build(),
        arg("jdbc:mariadb:loadbalance://127.0.0.1:33,mdb.host/mdbdb")
            .setSystem(MARIADB)
            .setHost("127.0.0.1")
            .setPort(33)
            .setNamespace("mdbdb")
            .setServerAddressGroup("127.0.0.1:33,mdb.host:3306")
            .build(),
        arg("jdbc:mariadb:loadbalance://127.0.0.1:33/mdbdb")
            .setSystem(MARIADB)
            .setHost("127.0.0.1")
            .setPort(33)
            .setNamespace("mdbdb")
            .build(),
        arg("jdbc:mariadb:loadbalance://[2001:0660:7401:0200:0000:0000:0edf:bdd7]:33,mdb.host/mdbdb")
            .setSystem(MARIADB)
            .setHost("2001:0660:7401:0200:0000:0000:0edf:bdd7")
            .setPort(33)
            .setNamespace("mdbdb")
            .setServerAddressGroup("[2001:0660:7401:0200:0000:0000:0edf:bdd7]:33,mdb.host:3306")
            .build(),
        arg("jdbc:mariadb://address=(host=mdb.host)(port=33)/mdbdb")
            .setSystem(MARIADB)
            .setHost("mdb.host")
            .setPort(33)
            .setNamespace("mdbdb")
            .build(),
        arg("jdbc:mariadb:replication://localhost:33,anotherhost:3306/mdbdb")
            .setSystem(MARIADB)
            .setHost("localhost")
            .setPort(33)
            .setNamespace("mdbdb")
            .setServerAddressGroup("localhost:33,anotherhost:3306")
            .build(),
        arg("jdbc:mariadb:loadbalance://localhost")
            .setSystem(MARIADB)
            .setHost("localhost")
            .setPort(3306)
            .build(),
        arg("jdbc:mariadb:loadbalance://host:3306") // with port but no slash
            .setSystem(MARIADB)
            .setHost("host")
            .setPort(3306)
            .build(),
        arg("jdbc:mariadb:failover://[::1]:3306") // IPv6 without slash
            .setSystem(MARIADB)
            .setHost("::1")
            .setPort(3306)
            .build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("mariaDbArguments")
  void testMariaDbParsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  private static Stream<Arguments> sqlServerArguments() {
    return argsWithDefaultPort(
        1433,
        // https://docs.microsoft.com/en-us/sql/connect/jdbc/building-the-connection-url
        arg("jdbc:microsoft:sqlserver://;")
            .setSystem("microsoft.sql_server")
            .setHost("localhost")
            .setPort(1433)
            .build(),
        arg("jdbc:sqlserver://;serverName=3ffe:8311:eeee:f70f:0:5eae:10.203.31.9")
            .setSystem("microsoft.sql_server")
            .setHost("3ffe:8311:eeee:f70f:0:5eae:10.203.31.9")
            .setPort(1433)
            .build(),
        arg("jdbc:sqlserver://;serverName=2001:0db8:85a3:0000:0000:8a2e:0370:7334")
            .setSystem("microsoft.sql_server")
            .setHost("2001:0db8:85a3:0000:0000:8a2e:0370:7334")
            .setPort(1433)
            .build(),
        arg("jdbc:sqlserver://;serverName=[3ffe:8311:eeee:f70f:0:5eae:10.203.31.9]:43")
            .setSystem("microsoft.sql_server")
            .setHost("3ffe:8311:eeee:f70f:0:5eae:10.203.31.9")
            .setPort(43)
            .build(),
        arg("jdbc:sqlserver://;serverName=3ffe:8311:eeee:f70f:0:5eae:10.203.31.9\\ssinstance")
            .setSystem("microsoft.sql_server")
            .setHost("3ffe:8311:eeee:f70f:0:5eae:10.203.31.9")
            .setPort(1433)
            .setNamespace("ssinstance")
            .build(),
        arg("jdbc:sqlserver://;serverName=[3ffe:8311:eeee:f70f:0:5eae:10.203.31.9\\ssinstance]:43")
            .setSystem("microsoft.sql_server")
            .setHost("3ffe:8311:eeee:f70f:0:5eae:10.203.31.9")
            .setPort(43)
            .setNamespace("ssinstance")
            .build(),
        arg("jdbc:sqlserver://[3ffe:8311:eeee:f70f:0:5eae:10.203.31.9]\\ssinstance;databaseName=ssdb")
            .setSystem("microsoft.sql_server")
            .setHost("3ffe:8311:eeee:f70f:0:5eae:10.203.31.9")
            .setPort(1433)
            .setNamespace("ssinstance|ssdb")
            .build(),
        arg("jdbc:sqlserver://[::1]:1433;databaseName=ssdb")
            .setSystem("microsoft.sql_server")
            .setHost("::1")
            .setPort(1433)
            .setNamespace("ssdb")
            .build(),
        arg("jdbc:sqlserver://ss.host1;instanceName=instance1;databaseName=ssdb")
            .setSystem("microsoft.sql_server")
            .setHost("ss.host1")
            .setPort(1433)
            .setNamespace("ssdb")
            .build(),
        arg("jdbc:microsoft:sqlserver://;")
            .setProperties(stdProps())
            .setSystem("microsoft.sql_server")
            .setHost("stdServerName")
            .setPort(9999)
            .setNamespace("stdDatabaseName")
            .build(),
        arg("jdbc:sqlserver://SS.Host\\NamedInstance:44;DatabaseName=SalesDb;user=ssuser;password=pw")
            .setSystem("microsoft.sql_server")
            .setHost("SS.Host")
            .setPort(44)
            .setNamespace("NamedInstance|SalesDb")
            .build(),
        arg("jdbc:sqlserver://;ServerName=SS.Host%5CNamedInstance:44;DatabaseName=;")
            .setSystem("microsoft.sql_server")
            .setHost("SS.Host")
            .setPort(44)
            .setNamespace("NamedInstance")
            .build(),
        arg("jdbc:sqlserver://ss.host;serverName=althost;DatabaseName=ssdb;")
            .setSystem("microsoft.sql_server")
            .setHost("ss.host")
            .setPort(1433)
            .setNamespace("ssdb")
            .build(),
        // database= alias (shorthand for databaseName)
        arg("jdbc:sqlserver://ss.host;database=ssdb;")
            .setSystem("microsoft.sql_server")
            .setHost("ss.host")
            .setPort(1433)
            .setNamespace("ssdb")
            .build(),
        arg("jdbc:sqlserver://ss.host\\ssinstance:44;database=ssdb;user=ssuser")
            .setSystem("microsoft.sql_server")
            .setHost("ss.host")
            .setPort(44)
            .setNamespace("ssinstance|ssdb")
            .build(),
        arg("jdbc:microsoft:sqlserver://ss.host:44;DatabaseName=ssdb;user=ssuser;password=pw;user=ssuser2;")
            .setSystem("microsoft.sql_server")
            .setHost("ss.host")
            .setPort(44)
            .setNamespace("ssdb")
            .build(),
        arg("jdbc:sqlserver://ss.host:44/urldb;user=ssuser")
            .setProperties(stdProps())
            .setSystem("microsoft.sql_server")
            .setHost("stdServerName")
            .setPort(9999)
            .setNamespace("stdDatabaseName")
            .build(),
        arg("jdbc:sqlserver://ss.host\\ssinstance:44;databaseName=urldb;user=ssuser")
            .setProperties(stdProps())
            .setSystem("microsoft.sql_server")
            .setHost("stdServerName")
            .setPort(9999)
            .setNamespace("ssinstance|stdDatabaseName")
            .build(),

        // http://jtds.sourceforge.net/faq.html#urlFormat
        arg("jdbc:jtds:sqlserver://ss.host/ssdb")
            .setSystem("microsoft.sql_server")
            .setHost("ss.host")
            .setPort(1433)
            .setNamespace("ssdb")
            .build(),
        arg("jdbc:jtds:sqlserver://ss.host:1433/ssdb")
            .setSystem("microsoft.sql_server")
            .setHost("ss.host")
            .setPort(1433)
            .setNamespace("ssdb")
            .build(),
        arg("jdbc:jtds:sqlserver://ss.host:1433/ssdb;user=ssuser")
            .setSystem("microsoft.sql_server")
            .setHost("ss.host")
            .setPort(1433)
            .setNamespace("ssdb")
            .build(),
        arg("jdbc:jtds:sqlserver://SS.Host/SalesDb;INSTANCE=NamedInstance")
            .setSystem("microsoft.sql_server")
            .setHost("SS.Host")
            .setPort(1433)
            .setNamespace("NamedInstance|SalesDb")
            .build(),
        arg("jdbc:jtds:sqlserver://ss.host:1444/ssdb;instance=ssinstance")
            .setSystem("microsoft.sql_server")
            .setHost("ss.host")
            .setPort(1444)
            .setNamespace("ssinstance|ssdb")
            .build(),
        arg("jdbc:jtds:sqlserver://ss.host:1433/ssdb;instance=ssinstance;user=ssuser")
            .setSystem("microsoft.sql_server")
            .setHost("ss.host")
            .setPort(1433)
            .setNamespace("ssinstance|ssdb")
            .build(),
        // instance without database — namespace is just the instance name
        arg("jdbc:jtds:sqlserver://ss.host;instance=ssinstance")
            .setSystem("microsoft.sql_server")
            .setHost("ss.host")
            .setPort(1433)
            .setNamespace("ssinstance")
            .build(),
        // database= alias (shorthand for databaseName) in jTDS URLs
        arg("jdbc:jtds:sqlserver://ss.host/ssdb;instance=ssinstance;database=otherdb")
            .setSystem("microsoft.sql_server")
            .setHost("ss.host")
            .setPort(1433)
            .setNamespace("ssinstance|ssdb")
            .build(),
        // database= param provides database name when there's no URL path
        arg("jdbc:jtds:sqlserver://ss.host;instance=ssinstance;database=ssdb")
            .setSystem("microsoft.sql_server")
            .setHost("ss.host")
            .setPort(1433)
            .setNamespace("ssinstance|ssdb")
            .build(),
        arg("jdbc:jtds:sqlserver://ss.host:1444/urldb")
            .setProperties(stdProps())
            .setSystem("microsoft.sql_server")
            .setHost("stdServerName")
            .setPort(9999)
            .setNamespace("stdDatabaseName")
            .build(),
        arg("jdbc:jtds:sqlserver://ss.host:1444/urldb;instance=ssinstance")
            .setProperties(stdProps())
            .setSystem("microsoft.sql_server")
            .setHost("stdServerName")
            .setPort(9999)
            .setNamespace("ssinstance|stdDatabaseName")
            .build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("sqlServerArguments")
  void testSqlServerParsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  @Test
  void sqlServerDataSourceFailoverPartnerOverridesUrlPartner() {
    Properties properties = new Properties();
    properties.setProperty("serverName", "property.host1");
    properties.setProperty("instanceName", "propertyInstance");
    properties.setProperty("portNumber", "1444");
    properties.setProperty("failoverPartner", "property.host2");

    DbInfo info = parse("jdbc:sqlserver://url.host1:1433;failoverPartner=url.host2", properties);

    assertThat(info.getConfiguredServerTarget())
        .isEqualTo(ServerTarget.create("property.host1:1444,property.host2:1433", null));
  }

  @Test
  void oracleEasyConnectListParsesFirstEndpointAndService() {
    DbInfo info =
        parse(
            "jdbc:oracle:thin:@TCPS://[2001:db8::1]:2521,"
                + "[2001:db8::2]:2521/SalesService?retry_count=3",
            null);

    assertThat(info.getDbNamespace()).isEqualTo("SalesService");
    assertThat(info.getConfiguredServerTarget())
        .isEqualTo(ServerTarget.create("[2001:db8::1]:2521,[2001:db8::2]:2521", null));
  }

  @Test
  void oracleLdapDiscoveryTargetOmitsConnectionParameters() {
    DbInfo info =
        parse(
            "jdbc:oracle:thin:@ldap://Orcl.Host:389/some,cn=OracleContext,dc=com"
                + "?connect_timeout=5",
            null);

    assertThat(info.getConfiguredServerTarget())
        .isEqualTo(ServerTarget.create("ldap://Orcl.Host:389/some,cn=OracleContext,dc=com", null));
  }

  private static Stream<Arguments> oracleArguments() {
    return argsWithDefaultPort(
        1521,
        // https://docs.oracle.com/cd/B28359_01/java.111/b31224/urls.htm
        // https://docs.oracle.com/cd/B28359_01/java.111/b31224/jdbcthin.htm
        arg("jdbc:oracle:thin:orcluser/PW@localhost:55:orclsn")
            .setSystem("oracle.db")
            .setHost("localhost")
            .setPort(55)
            .setNamespace("orclsn")
            .build(),
        arg("jdbc:oracle:thin:orcluser/PW@//orcl.host:55/orclsn")
            .setSystem("oracle.db")
            .setHost("orcl.host")
            .setPort(55)
            .setNamespace("orclsn")
            .build(),
        arg("jdbc:oracle:thin:orcluser/PW@127.0.0.1:orclsn")
            .setSystem("oracle.db")
            .setHost("127.0.0.1")
            .setPort(1521) // Default Oracle port assumed as not specified in the URL
            .setNamespace("orclsn")
            .build(),
        arg("jdbc:oracle:thin:orcluser/PW@//orcl.host/orclsn")
            .setSystem("oracle.db")
            .setHost("orcl.host")
            .setPort(1521) // Default Oracle port assumed as not specified in the URL
            .setNamespace("orclsn")
            .build(),
        arg("jdbc:oracle:thin:@//orcl.host:55/orclsn")
            .setSystem("oracle.db")
            .setHost("orcl.host")
            .setPort(55)
            .setNamespace("orclsn")
            .build(),
        arg("jdbc:oracle:thin:@ldap://orcl.host:55/some,cn=OracleContext,dc=com")
            .setSystem("oracle.db")
            .setHost("orcl.host")
            .setPort(55)
            .setNamespace("some,cn=OracleContext,dc=com")
            .setConfiguredServerTarget("ldap://orcl.host:55/some,cn=OracleContext,dc=com", null)
            .build(),
        arg("jdbc:oracle:thin:@ldaps://orcl.host:636/some,cn=OracleContext,dc=com")
            .setSystem("oracle.db")
            .setHost("orcl.host")
            .setPort(636)
            .setNamespace("some,cn=OracleContext,dc=com")
            .setConfiguredServerTarget("ldaps://orcl.host:636/some,cn=OracleContext,dc=com", null)
            .build(),
        arg("jdbc:oracle:thin:127.0.0.1:orclsn")
            .setSystem("oracle.db")
            .setHost("127.0.0.1")
            .setPort(1521) // Default Oracle port assumed as not specified in the URL
            .setNamespace("orclsn")
            .build(),
        arg("jdbc:oracle:thin:orcl.host:orclsn")
            .setProperties(stdProps())
            .setSystem("oracle.db")
            .setHost("orcl.host")
            .setPort(9999)
            .setNamespace("orclsn")
            .build(),
        arg("jdbc:oracle:thin:@(Description=(Address=(Protocol=TCP)(Host=127.0.0.1)(Port=666))"
                + "(Connect_Data=(Server=DEDICATED)(Service_Name=SalesService)))")
            .setSystem("oracle.db")
            .setHost("127.0.0.1")
            .setPort(666)
            .setNamespace("SalesService")
            .build(),
        arg("jdbc:oracle:thin:@ ( description = (connect_timeout=90)(retry_count=20)(retry_delay=3) (transport_connect_timeout=3000) (address_list = (load_balance = on) (failover = on) (address = (protocol = tcp)(host = orcl.host1 )(port = 1521 )) (address = (protocol = tcp)(host = orcl.host2)(port = 1521)) (address = (protocol = tcp)(host = orcl.host3)(port = 1521)) (address = (protocol = tcp)(host = orcl.host4)(port = 1521)) ) (connect_data = (server = dedicated) (service_name = orclsn)))")
            .setSystem("oracle.db")
            .setHost("orcl.host1")
            .setPort(1521)
            .setNamespace("orclsn")
            .setServerAddressGroup("orcl.host1,orcl.host2,orcl.host3,orcl.host4")
            .build(),

        // https://docs.oracle.com/cd/B28359_01/java.111/b31224/instclnt.htm
        arg("jdbc:oracle:drivertype:orcluser/PW@orcl.host:55/orclsn")
            .setSystem("oracle.db")
            .setHost("orcl.host")
            .setPort(55)
            .setNamespace("orclsn")
            .build(),
        arg("jdbc:oracle:oci8:@")
            .setSystem("oracle.db")
            .setPort(1521)
            .setNoConfiguredTarget()
            .build(),
        arg("jdbc:oracle:oci8:@")
            .setProperties(stdProps())
            .setSystem("oracle.db")
            .setHost("stdServerName")
            .setPort(9999)
            .setNamespace("stdDatabaseName")
            .build(),
        arg("jdbc:oracle:oci8:@orclsn")
            .setSystem("oracle.db")
            .setPort(1521)
            .setNamespace("orclsn")
            .setNoConfiguredTarget()
            .build(),
        arg("jdbc:oracle:oci:@(DESCRIPTION=(ADDRESS=(PROTOCOL=TCP)(HOST=orcl.host)(PORT=55))(CONNECT_DATA=(SERVICE_NAME=orclsn)))")
            .setSystem("oracle.db")
            .setHost("orcl.host")
            .setPort(55)
            .setNamespace("orclsn")
            .build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("oracleArguments")
  void testOracleParsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  private static Stream<Arguments> db2Arguments() {
    return argsWithDefaultPort(
        50000,
        // https://www.ibm.com/support/knowledgecenter/en/SSEPEK_10.0.0/java/src/tpc/imjcc_tjvjcccn.html
        // https://www.ibm.com/support/knowledgecenter/en/SSEPGG_10.5.0/com.ibm.db2.luw.apdv.java.doc/src/tpc/imjcc_r0052342.html
        arg("jdbc:db2://db2.host").setSystem("ibm.db2").setHost("db2.host").setPort(50000).build(),
        arg("jdbc:db2://db2.host")
            .setProperties(stdProps())
            .setSystem("ibm.db2")
            .setHost("db2.host")
            .setPort(9999)
            .setNamespace("stdDatabaseName")
            .build(),
        arg("jdbc:db2://db2.host:77/db2db:user=db2user;password=PW;")
            .setSystem("ibm.db2")
            .setHost("db2.host")
            .setPort(77)
            .setNamespace("db2db")
            .build(),
        arg("jdbc:db2://db2.host:77/db2db:user=db2user;password=PW;")
            .setProperties(stdProps())
            .setSystem("ibm.db2")
            .setHost("db2.host")
            .setPort(77)
            .setNamespace("db2db")
            .build(),
        arg("jdbc:as400://AS.Host:66/SalesDb:user=asuser;password=PW;")
            .setSystem("ibm.db2")
            .setHost("AS.Host")
            .setPort(66)
            .setNamespace("SalesDb")
            .build(),
        // literal IPv6 address: server.address holds the address without the URL brackets
        arg("jdbc:db2://[::1]:77/db2db")
            .setSystem("ibm.db2")
            .setHost("::1")
            .setPort(77)
            .setNamespace("db2db")
            .build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("db2Arguments")
  void testDb2Parsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  private static Stream<Arguments> sapArguments() {
    return args(
        // https://help.sap.com/viewer/0eec0d68141541d1b07893a39944924e/2.0.03/en-US/ff15928cf5594d78b841fbbe649f04b4.html
        arg("jdbc:sap://sap.host").setSystem("sap.hana").setHost("sap.host").build(),
        arg("jdbc:sap://sap.host")
            .setProperties(stdProps())
            .setSystem("sap.hana")
            .setHost("sap.host")
            .setPort(9999)
            .setNamespace("stdDatabaseName")
            .build(),
        arg("jdbc:sap://sap.host:88/?databaseName=sapdb&user=sapuser&password=PW")
            .setSystem("sap.hana")
            .setHost("sap.host")
            .setPort(88)
            .setNamespace("sapdb")
            .build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("sapArguments")
  void testSapParsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  private static Stream<Arguments> informixArguments() {
    return argsWithDefaultPort(
        9088,
        // https://www.ibm.com/support/pages/how-configure-informix-jdbc-connection-string-connect-group
        arg("jdbc:informix-sqli://infxhost:99/SalesDb:INFORMIXSERVER=infxsn;user=infxuser;password=PW")
            .setSystem("ibm.informix")
            .setHost("infxhost")
            .setPort(99)
            .setNamespace("SalesDb")
            .build(),
        arg("jdbc:informix-sqli://localhost:9088/stores_demo:INFORMIXSERVER=informix")
            .setSystem("ibm.informix")
            .setHost("localhost")
            .setPort(9088)
            .setNamespace("stores_demo")
            .build(),
        arg("jdbc:informix-sqli://infxhost:99")
            .setSystem("ibm.informix")
            .setHost("infxhost")
            .setPort(99)
            .build(),
        arg("jdbc:informix-sqli://infxhost/")
            .setSystem("ibm.informix")
            .setHost("infxhost")
            .setPort(9088)
            .build(),
        arg("jdbc:informix-sqli:").setSystem("ibm.informix").setPort(9088).build(),

        // https://www.ibm.com/docs/en/informix-servers/12.10?topic=method-format-database-urls
        arg("jdbc:informix-direct://infxdb:999;user=infxuser;password=PW")
            .setSystem("ibm.informix")
            .setNamespace("infxdb")
            .build(),
        arg("jdbc:informix-direct://infxdb;user=infxuser;password=PW")
            .setSystem("ibm.informix")
            .setNamespace("infxdb")
            .build(),
        arg("jdbc:informix-direct://infxdb")
            .setSystem("ibm.informix")
            .setNamespace("infxdb")
            .build(),
        arg("jdbc:informix-direct:").setSystem("ibm.informix").build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("informixArguments")
  void testInformixParsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  private static Stream<Arguments> h2Arguments() {
    return args(
        // http://www.h2database.com/html/features.html#database_url
        arg("jdbc:h2:mem:").setSystem("h2database").build(),
        arg("jdbc:h2:mem:")
            .setProperties(stdProps())
            .setSystem("h2database")
            .setNamespace("stdDatabaseName")
            .build(),
        arg("jdbc:h2:mem:SalesDb").setSystem("h2database").setNamespace("SalesDb").build(),
        arg("jdbc:h2:MEM:SalesDb").setSystem("h2database").setNamespace("MEM:SalesDb").build(),
        arg("jdbc:h2:tcp://h2.host:111/path/h2db;user=h2user;password=PW")
            .setSystem("h2database")
            .setHost("h2.host")
            .setPort(111)
            .setNamespace("path/h2db")
            .build(),
        arg("jdbc:h2:ssl://h2.host:111/path/h2db;user=h2user;password=PW")
            .setSystem("h2database")
            .setHost("h2.host")
            .setPort(111)
            .setNamespace("path/h2db")
            .build(),
        arg("jdbc:h2:/data/h2file").setSystem("h2database").setNamespace("/data/h2file").build(),
        arg("jdbc:h2:file:~/h2file;USER=h2user;PASSWORD=PW")
            .setSystem("h2database")
            .setNamespace("~/h2file")
            .build(),
        arg("jdbc:h2:file:/data/h2file")
            .setSystem("h2database")
            .setNamespace("/data/h2file")
            .build(),
        arg("jdbc:h2:file:C:/data/h2file")
            .setSystem("h2database")
            .setNamespace("C:/data/h2file")
            .build(),
        arg("jdbc:h2:zip:~/db.zip!/h2zip")
            .setSystem("h2database")
            .setNamespace("~/db.zip!/h2zip")
            .build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("h2Arguments")
  void testH2Parsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  private static Stream<Arguments> hsqlDbArguments() {
    return args(
        // http://hsqldb.org/doc/2.0/guide/dbproperties-chapt.html
        arg("jdbc:hsqldb:hsdb").setSystem(HSQLDB).setNamespace("hsdb").build(),
        arg("jdbc:hsqldb:hsdb")
            .setProperties(stdProps())
            .setSystem(HSQLDB)
            .setNamespace("hsdb")
            .build(),
        arg("jdbc:hsqldb:mem:hsdb").setSystem(HSQLDB).setNamespace("hsdb").build(),
        arg("jdbc:hsqldb:mem:hsdb;shutdown=true").setSystem(HSQLDB).setNamespace("hsdb").build(),
        arg("jdbc:hsqldb:mem:hsdb?shutdown=true").setSystem(HSQLDB).setNamespace("hsdb").build(),
        arg("jdbc:hsqldb:file:hsdb").setSystem(HSQLDB).setNamespace("hsdb").build(),
        arg("jdbc:hsqldb:file:hsdb;user=aUserName;password=3xLVz")
            .setSystem(HSQLDB)
            .setNamespace("hsdb")
            .build(),
        arg("jdbc:hsqldb:file:hsdb;create=false?user=aUserName&password=3xLVz")
            .setSystem(HSQLDB)
            .setNamespace("hsdb")
            .build(),
        arg("jdbc:hsqldb:FILE:/loc/SalesDb").setSystem(HSQLDB).setNamespace("/loc/SalesDb").build(),
        arg("jdbc:hsqldb:file:C:/hsdb").setSystem(HSQLDB).setNamespace("C:/hsdb").build(),
        arg("jdbc:hsqldb:res:hsdb").setSystem(HSQLDB).setNamespace("hsdb").build(),
        arg("jdbc:hsqldb:res:/cp/hsdb").setSystem(HSQLDB).setNamespace("/cp/hsdb").build(),
        arg("jdbc:hsqldb:hsql://hs.host:333/hsdb")
            .setSystem(HSQLDB)
            .setHost("hs.host")
            .setPort(333)
            .setNamespace("hsdb")
            .build(),
        arg("jdbc:hsqldb:hsqls://hs.host/hsdb")
            .setSystem(HSQLDB)
            .setHost("hs.host")
            .setPort(9001)
            .setConfiguredServerTarget("hs.host", null)
            .setNamespace("hsdb")
            .build(),
        arg("jdbc:hsqldb:http://hs.host")
            .setSystem(HSQLDB)
            .setHost("hs.host")
            .setPort(80)
            .setConfiguredServerTarget("hs.host", null)
            .build(),
        arg("jdbc:hsqldb:http://hs.host:333/hsdb")
            .setSystem(HSQLDB)
            .setHost("hs.host")
            .setPort(333)
            .setNamespace("hsdb")
            .build(),
        arg("jdbc:hsqldb:https://127.0.0.1/hsdb")
            .setSystem(HSQLDB)
            .setHost("127.0.0.1")
            .setPort(443)
            .setConfiguredServerTarget("127.0.0.1", null)
            .setNamespace("hsdb")
            .build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("hsqlDbArguments")
  void testHsqlDbParsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  private static Stream<Arguments> derbyArguments() {
    return argsWithDefaultPort(
        1527,
        // https://db.apache.org/derby/papers/DerbyClientSpec.html#Connection+URL+Format
        // https://db.apache.org/derby/docs/10.8/devguide/cdevdvlp34964.html
        arg("jdbc:derby:derbydb").setSystem(DERBY).setNamespace("derbydb").build(),
        arg("jdbc:derby:derbydb")
            .setProperties(stdProps())
            .setSystem(DERBY)
            .setNamespace("derbydb")
            .build(),
        arg("jdbc:derby:derbydb;user=derbyuser;password=pw")
            .setSystem(DERBY)
            .setNamespace("derbydb")
            .build(),
        arg("jdbc:derby:memory:derbydb").setSystem(DERBY).setNamespace("derbydb").build(),
        arg("jdbc:derby:memory:;databaseName=derbydb")
            .setSystem(DERBY)
            .setNamespace("derbydb")
            .build(),
        arg("jdbc:derby:memory:derbydb;databaseName=altdb")
            .setSystem(DERBY)
            .setNamespace("derbydb")
            .build(),
        arg("jdbc:derby:memory:derbydb;user=derbyuser;password=pw")
            .setSystem(DERBY)
            .setNamespace("derbydb")
            .build(),
        arg("jdbc:derby://Derby.Host:222/memory:derbydb;create=true")
            .setSystem(DERBY)
            .setHost("Derby.Host")
            .setPort(222)
            .setNamespace("derbydb")
            .build(),
        arg("jdbc:derby://derby.host/memory:derbydb;create=true;user=derbyuser;password=pw")
            .setSystem(DERBY)
            .setHost("derby.host")
            .setPort(1527)
            .setNamespace("derbydb")
            .build(),
        arg("jdbc:derby://127.0.0.1:1527/memory:derbydb;create=true;user=derbyuser;password=pw")
            .setSystem(DERBY)
            .setHost("127.0.0.1")
            .setPort(1527)
            .setNamespace("derbydb")
            .build(),
        arg("jdbc:derby:directory:derbydb;user=derbyuser;password=pw")
            .setSystem(DERBY)
            .setNamespace("derbydb")
            .build(),
        arg("jdbc:derby:classpath:/some/derbydb;user=derbyuser;password=pw")
            .setSystem(DERBY)
            .setNamespace("/some/derbydb")
            .build(),
        arg("jdbc:derby:jar:/derbydb;user=derbyuser;password=pw")
            .setSystem(DERBY)
            .setNamespace("/derbydb")
            .build(),
        arg("jdbc:derby:jar:(~/path/to/db.jar)/other/derbydb;user=derbyuser;password=pw")
            .setSystem(DERBY)
            .setNamespace("(~/path/to/db.jar)/other/derbydb")
            .build(),
        arg("jdbc:derby:directory:/path/to/SalesDb")
            .setSystem(DERBY)
            .setNamespace("SalesDb")
            .build(),
        arg("jdbc:derby:Directory:/path/to/SalesDb")
            .setSystem(DERBY)
            .setNamespace("Directory:/path/to/SalesDb")
            .build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("derbyArguments")
  void testDerbyParsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  private static Stream<Arguments> dataDirectArguments() {
    return args(
        // https://docs.progress.com/bundle/datadirect-connect-jdbc-51/page/URL-Formats-DataDirect-Connect-for-JDBC-Drivers.html
        arg("jdbc:datadirect:SQLServer://server_name:1433;DatabaseName=SalesDb")
            .setSystem("microsoft.sql_server")
            .setHost("server_name")
            .setPort(1433)
            .setNamespace("SalesDb")
            .build(),
        arg("jdbc:datadirect:oracle://server_name:1521;ServiceName=your_servicename")
            .setSystem("oracle.db")
            .setHost("server_name")
            .setPort(1521)
            .build(),
        arg("jdbc:datadirect:mysql://server_name:3306")
            .setSystem(MYSQL)
            .setHost("server_name")
            .setPort(3306)
            .build(),
        arg("jdbc:datadirect:postgresql://server_name:5432;DatabaseName=dbname")
            .setSystem(POSTGRESQL)
            .setHost("server_name")
            .setPort(5432)
            .setNamespace("dbname")
            .build(),
        arg("jdbc:datadirect:db2://server_name:50000;DatabaseName=dbname")
            .setSystem("ibm.db2")
            .setHost("server_name")
            .setPort(50000)
            .setNamespace("dbname")
            .build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("dataDirectArguments")
  void testDataDirectParsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  private static Stream<Arguments> tibcoArguments() {
    return args(
        // "the TIBCO JDBC drivers are based on the Progress DataDirect Connect drivers"
        // https://community.jaspersoft.com/documentation/tibco-jasperreports-server-administrator-guide/v601/working-data-sources
        arg("jdbc:tibcosoftware:sqlserver://server_name:1433;DatabaseName=dbname")
            .setSystem("microsoft.sql_server")
            .setHost("server_name")
            .setPort(1433)
            .setNamespace("dbname")
            .build(),
        arg("jdbc:tibcosoftware:oracle://server_name:1521;ServiceName=your_servicename")
            .setSystem("oracle.db")
            .setHost("server_name")
            .setPort(1521)
            .build(),
        arg("jdbc:tibcosoftware:mysql://server_name:3306")
            .setSystem(MYSQL)
            .setHost("server_name")
            .setPort(3306)
            .build(),
        arg("jdbc:tibcosoftware:postgresql://server_name:5432;DatabaseName=dbname")
            .setSystem(POSTGRESQL)
            .setHost("server_name")
            .setPort(5432)
            .setNamespace("dbname")
            .build(),
        arg("jdbc:tibcosoftware:db2://server_name:50000;DatabaseName=dbname")
            .setSystem("ibm.db2")
            .setHost("server_name")
            .setPort(50000)
            .setNamespace("dbname")
            .build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("tibcoArguments")
  void testTibcoParsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  private static Stream<Arguments> secretsManagerArguments() {
    return args(
        // https://docs.aws.amazon.com/secretsmanager/latest/userguide/retrieving-secrets_jdbc.html
        arg("jdbc-secretsmanager:mysql://example.com:50000")
            .setSystem(MYSQL)
            .setHost("example.com")
            .setPort(50000)
            .build(),
        arg("jdbc-secretsmanager:postgresql://example.com:50000/dbname")
            .setSystem(POSTGRESQL)
            .setHost("example.com")
            .setPort(50000)
            .setNamespace("dbname")
            .build(),
        arg("jdbc-secretsmanager:oracle:thin:@example.com:50000/ORCL")
            .setSystem("oracle.db")
            .setHost("example.com")
            .setPort(50000)
            .setNamespace("ORCL")
            .build(),
        arg("jdbc-secretsmanager:sqlserver://example.com:50000")
            .setSystem("microsoft.sql_server")
            .setHost("example.com")
            .setPort(50000)
            .build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("secretsManagerArguments")
  void testSecretsManagerParsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  private static Stream<Arguments> openTracingArguments() {
    return args(
        // https://github.com/opentracing-contrib/java-jdbc
        arg("jdbc:tracing:mysql://example.com:50000")
            .setSystem(MYSQL)
            .setHost("example.com")
            .setPort(50000)
            .build(),
        arg("jdbc:tracing:postgresql://example.com:50000/dbname")
            .setSystem(POSTGRESQL)
            .setHost("example.com")
            .setPort(50000)
            .setNamespace("dbname")
            .build(),
        arg("jdbc:tracing:oracle:thin:@example.com:50000/ORCL")
            .setSystem("oracle.db")
            .setHost("example.com")
            .setPort(50000)
            .setNamespace("ORCL")
            .build(),
        arg("jdbc:tracing:sqlserver://example.com:50000")
            .setSystem("microsoft.sql_server")
            .setHost("example.com")
            .setPort(50000)
            .build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("openTracingArguments")
  void testOpenTracingParsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  private static Stream<Arguments> oceanbaseArguments() {
    return args(
        // https://en.oceanbase.com/
        arg("jdbc:oceanbase://host:3306/test")
            .setSystem("oceanbase")
            .setHost("host")
            .setPort(3306)
            .setNamespace("test")
            .build(),
        arg("jdbc:oceanbase:oracle://host:1521")
            .setSystem("oracle.db")
            .setHost("host")
            .setPort(1521)
            .build(),
        arg("jdbc:oceanbase:Oracle://HOST:1521/SalesDb")
            .setSystem("oracle.db")
            .setHost("HOST")
            .setPort(1521)
            .setNamespace("SalesDb")
            .build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("oceanbaseArguments")
  void testOceasbaseParsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  private static Stream<Arguments> lindormArguments() {
    return args(
        // https://www.alibabacloud.com/help/en/lindorm/user-guide/view-endpoints
        arg("jdbc:lindorm:table:url=http://HOST:30060/SalesDb")
            .setSystem("lindorm")
            .setHost("HOST")
            .setNamespace("SalesDb")
            .setPort(30060)
            .build(),
        arg("jdbc:lindorm:table:URL=http://HOST:30060/SalesDb")
            .setSystem("lindorm")
            .setHost("HOST")
            .setNamespace("SalesDb")
            .setPort(30060)
            .build(),
        arg("jdbc:lindorm:tsdb:url=http://host:8242/test")
            .setSystem("lindorm")
            .setHost("host")
            .setPort(8242)
            .setNamespace("test")
            .build(),
        arg("jdbc:lindorm:search:url=http://host:30070/test")
            .setSystem("lindorm")
            .setHost("host")
            .setNamespace("test")
            .setPort(30070)
            .build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("lindormArguments")
  void testLindormManagerParsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  private static Stream<Arguments> polardbArguments() {
    return argsWithDefaultPort(
        1521,
        arg("jdbc:polardb://example.com:1901")
            .setSystem("polardb")
            .setHost("example.com")
            .setPort(1901)
            .build(),
        arg("jdbc:polardb://example.com")
            .setSystem("polardb")
            .setHost("example.com")
            .setPort(1521)
            .build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("polardbArguments")
  void testPolardbParsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  private static Stream<Arguments> amazonAuroraArguments() {
    return argsWithDefaultPort(
        5432,
        // https://docs.aws.amazon.com/aurora-dsql/latest/userguide/SECTION_program-with-jdbc-connector.html
        arg("jdbc:aws-dsql:postgresql://your-cluster.dsql.us-east-1.on.aws/postgres")
            .setSystem(POSTGRESQL)
            .setHost("your-cluster.dsql.us-east-1.on.aws")
            .setPort(5432)
            .setNamespace("postgres")
            .build(),
        arg("jdbc:aws-dsql:postgresql://your-cluster.dsql.us-east-1.on.aws:5432/postgres?user=admin")
            .setSystem(POSTGRESQL)
            .setHost("your-cluster.dsql.us-east-1.on.aws")
            .setPort(5432)
            .setNamespace("postgres|admin")
            .build(),
        // https://docs.aws.amazon.com/AmazonRDS/latest/AuroraUserGuide/Aurora.Connecting.html#Aurora.Connecting.JDBCDriverMySQL
        arg("jdbc:aws-wrapper:mysql://")
            .setSystem(MYSQL)
            .setHost("localhost")
            .setPort(3306)
            .setNoConfiguredTarget()
            .build(),
        arg("jdbc:aws-wrapper:mariadb://mdb.host:33/mdbdb?user=mdbuser&password=PW")
            .setSystem(MARIADB)
            .setHost("mdb.host")
            .setPort(33)
            .setNamespace("mdbdb")
            .build(),
        // https://docs.aws.amazon.com/AmazonRDS/latest/AuroraUserGuide/Aurora.Connecting.html#Aurora.Connecting.JDBCDriverPostgreSQL
        arg("jdbc:aws-wrapper:postgresql://")
            .setSystem(POSTGRESQL)
            .setHost("localhost")
            .setPort(5432)
            .setNoConfiguredTarget()
            .build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("amazonAuroraArguments")
  void testAmazonAuroraParsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  private static Stream<Arguments> sqliteArguments() {
    return args(
        arg("jdbc:sqlite:").setSystem("sqlite").build(),
        arg("jdbc:sqlite:memory:").setSystem("sqlite").build(),
        arg("jdbc:sqlite:file:/path/SalesDb?mode=memory")
            .setSystem("sqlite")
            .setNamespace("/path/SalesDb")
            .build(),
        arg("jdbc:sqlite:file:/path/SalesDb?MODE=MEMORY")
            .setSystem("sqlite")
            .setNamespace("SalesDb")
            .build(),
        arg("jdbc:sqlite:/tmp/app.db").setSystem("sqlite").setNamespace("app.db").build(),
        arg("jdbc:sqlite:file:app.db").setSystem("sqlite").setNamespace("app.db").build(),
        arg("jdbc:sqlite:resource:db").setSystem("sqlite").setNamespace("db").build(),
        arg("jdbc:sqlite:resource:dir/db").setSystem("sqlite").setNamespace("db").build());
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("sqliteArguments")
  void testSqliteParsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  private static Stream<Arguments> serverAddressGroupArguments() {
    return args(
        // https://jdbc.postgresql.org/documentation/use/#connection-fail-over
        arg("jdbc:postgresql://pg.host1:5432,pg.host2:5433/pgdb")
            .setSystem(POSTGRESQL)
            .setHost("localhost")
            .setPort(5432)
            .setNamespace("pgdb")
            .setServerAddressGroup("pg.host1:5432,pg.host2:5433")
            .build(),
        arg("jdbc:postgresql://pg.host1,pg.host2/pgdb")
            .setSystem(POSTGRESQL)
            .setHost("localhost")
            .setPort(5432)
            .setNamespace("pgdb")
            .setServerAddressGroup("pg.host1,pg.host2")
            .build(),
        // a bracketed ipv6 host list is not a legal registry-based authority either, so the uri
        // parse fails and the database name is not read
        arg("jdbc:postgresql://[2001:db8::1]:5432,[2001:db8::2]:5433/pgdb")
            .setSystem(POSTGRESQL)
            .setHost("localhost")
            .setPort(5432)
            .setServerAddressGroup("[2001:db8::1]:5432,[2001:db8::2]:5433")
            .build(),
        arg("jdbc:postgresql://pguser:pgpass@pg.host1:5432,pg.host2:5432/pgdb?ssl=true#frag")
            .setSystem(POSTGRESQL)
            .setHost("localhost")
            .setPort(5432)
            .setNamespace("pgdb")
            .setServerAddressGroup("pg.host1,pg.host2")
            .build(),
        // the user info of a url shaped authority ends at its last '@', so a password that holds a
        // comma cannot leave a fragment of itself among the hosts
        arg("jdbc:postgresql://pguser:p,ss@pg.host1:5432,pg.host2:5433/pgdb")
            .setSystem(POSTGRESQL)
            .setHost("localhost")
            .setPort(5432)
            .setNamespace("pgdb")
            .setServerAddressGroup("pg.host1:5432,pg.host2:5433")
            .build(),
        // a password that holds a parenthesis makes the authority look like an address block, and
        // an entry that still carries an '@' is dropped rather than reported
        arg("jdbc:postgresql://pguser:p(x)y@pg.host1:5432,pg.host2:5433/pgdb")
            .setSystem(POSTGRESQL)
            .setHost("localhost")
            .setPort(5432)
            .setNamespace("pgdb")
            .setMultiTarget()
            .build(),
        // https://dev.mysql.com/doc/connector-j/en/connector-j-multi-host-connections.html
        arg("jdbc:mysql://mysql.host1:3306,mysql.host2:3307/mydb")
            .setSystem(MYSQL)
            .setHost("localhost")
            .setPort(3306)
            .setNamespace("mydb")
            .setServerAddressGroup("mysql.host1:3306,mysql.host2:3307")
            .build(),
        // Percent-encoded credentials inside address properties must not affect host boundaries.
        arg("jdbc:mysql:replication://address=(host=mdb.host1)(port=33)(user=mdbuser)"
                + "(password=p%40ss,w0rd),address=(host=mdb.host2)(port=3306)/mdbdb")
            .setSystem(MYSQL)
            .setHost("mdb.host1")
            .setPort(33)
            .setNamespace("mdbdb")
            .setServerAddressGroup("mdb.host1:33,mdb.host2:3306")
            .build(),
        // https://learn.microsoft.com/en-us/sql/connect/jdbc/setting-the-connection-properties
        arg("jdbc:sqlserver://ss.host1:1433;databaseName=ssdb;failoverPartner=ss.host2")
            .setSystem("microsoft.sql_server")
            .setHost("ss.host1")
            .setPort(1433)
            .setNamespace("ssdb")
            .setServerAddressGroup("ss.host1,ss.host2")
            .build(),
        arg("jdbc:sqlserver://ss.host1\\instance1:1433;databaseName=ssdb;"
                + "failoverPartner=ss.host2\\instance2")
            .setSystem("microsoft.sql_server")
            .setHost("ss.host1")
            .setPort(1433)
            .setNamespace("instance1|ssdb")
            .setServerAddressGroup("ss.host1,ss.host2\\instance2")
            .build(),
        arg("jdbc:sqlserver://SS.Host1;instanceName=Instance1;failoverPartner=SS.Host2")
            .setSystem("microsoft.sql_server")
            .setHost("SS.Host1")
            .setPort(1433)
            .setServerAddressGroup("SS.Host1\\Instance1,SS.Host2")
            .build(),
        arg("jdbc:sqlserver://[2001:db8::1]:1433;failoverPartner=2001:db8::2")
            .setSystem("microsoft.sql_server")
            .setHost("2001:db8::1")
            .setPort(1433)
            .setServerAddressGroup("2001:db8::1,2001:db8::2")
            .build(),
        // an ADDRESS_LIST is optional, a DESCRIPTION may hold the addresses directly
        arg("jdbc:oracle:thin:@(description=(address=(protocol=tcp)(host=orcl.host1)(port=1521))"
                + "(address=(protocol=tcp)(host=orcl.host2)(port=1522))"
                + "(connect_data=(service_name=orclsn)))")
            .setSystem("oracle.db")
            .setHost("orcl.host1")
            .setPort(1521)
            .setNamespace("orclsn")
            .setServerAddressGroup("orcl.host1:1521,orcl.host2:1522")
            .build(),
        // flattening a DESCRIPTION_LIST would lose each DESCRIPTION's CONNECT_DATA and options
        arg("jdbc:oracle:thin:@(description_list="
                + "(description=(address=(protocol=tcp)(host=orcl.host1)(port=1521))"
                + "(connect_data=(service_name=orclsn)))"
                + "(description=(address=(protocol=tcp)(host=orcl.host2)(port=1522))"
                + "(connect_data=(service_name=orclsn))))")
            .setSystem("oracle.db")
            .setHost("orcl.host1")
            .setPort(1521)
            .setNamespace("orclsn")
            .setMultiTarget()
            .build(),
        arg("jdbc:oracle:thin:@(description=(source_route=on)"
                + "(address=(protocol=tcp)(host=cman.host)(port=1630))"
                + "(address=(protocol=tcp)(host=orcl.host)(port=1521))"
                + "(connect_data=(service_name=orclsn)))")
            .setSystem("oracle.db")
            .setHost("cman.host")
            .setPort(1630)
            .setNamespace("orclsn")
            .setMultiTarget()
            .build(),
        arg("jdbc:oracle:thin:@//cman.host:1630,orcl.host:1521/orclsn?source_route=on")
            .setSystem("oracle.db")
            .setHost("cman.host")
            .setPort(1630)
            .setNamespace("orclsn")
            .setMultiTarget()
            .build(),
        arg("jdbc:mariadb:failover://mdb.host:3306/mdbdb")
            .setSystem(MARIADB)
            .setHost("mdb.host")
            .setPort(3306)
            .setConfiguredServerTarget("mdb.host", null)
            .setNamespace("mdbdb")
            .build(),
        // a single address block is not a group either, and its password stays out of every field
        arg("jdbc:mariadb:failover://address=(host=mdb.host)(port=3306)(user=mdbuser)"
                + "(password=p@ss,w0rd)/mdbdb")
            .setSystem(MARIADB)
            .setHost("mdb.host")
            .setPort(3306)
            .setConfiguredServerTarget("mdb.host", null)
            .setNamespace("mdbdb")
            .build());
  }

  private static Stream<Arguments> configuredOrderServerAddressGroupArguments() {
    return Stream.of(
        argumentSet(
            "reversed PostgreSQL targets with a duplicate",
            "jdbc:postgresql://pg.host2:5433,pg.host1:5432,pg.host2:5433/pgdb",
            "pg.host2:5433,pg.host1:5432,pg.host2:5433"),
        argumentSet(
            "PostgreSQL target-server selection order",
            "jdbc:postgresql://preferred.host,fallback.host/pgdb?targetServerType=primary",
            "preferred.host,fallback.host"),
        argumentSet(
            "MariaDB failover targets",
            "jdbc:mariadb:failover://primary.host:3306,secondary.host:3307/mdbdb",
            "primary.host:3306,secondary.host:3307"),
        argumentSet(
            "reversed MariaDB sequential targets",
            "jdbc:mariadb:sequential://mdb.host2:3307,mdb.host1:3306/mdbdb",
            "mdb.host2:3307,mdb.host1:3306"),
        argumentSet(
            "MariaDB replication targets",
            "jdbc:mariadb:replication://primary.host:3306,replica.host:3307/mdbdb",
            "primary.host:3306,replica.host:3307"),
        argumentSet(
            "MySQL configured replication roles",
            "jdbc:mysql:replication://address=(host=replica.host)(port=3307)(type=REPLICA),"
                + "address=(host=source.host)(port=3306)(type=SOURCE)/mydb",
            "replica.host:3307,source.host:3306"),
        argumentSet(
            "SQL Server principal and failover partner order",
            "jdbc:sqlserver://principal.host:1433;failoverPartner=partner.host:1444",
            "principal.host:1433,partner.host:1444"),
        argumentSet(
            "SQL Server IPv6 ports",
            "jdbc:sqlserver://[2001:db8::1]:1433;failoverPartner=[2001:db8::2]:1444",
            "[2001:db8::1]:1433,[2001:db8::2]:1444"),
        argumentSet(
            "Oracle address list order with a duplicate",
            "jdbc:oracle:thin:@(description=(address_list="
                + "(address=(protocol=tcp)(host=orcl.host2)(port=1522))"
                + "(address=(protocol=tcp)(host=orcl.host1)(port=1521))"
                + "(address=(protocol=tcp)(host=orcl.host2)(port=1522)))"
                + "(connect_data=(service_name=orclsn)))",
            "orcl.host2:1522,orcl.host1:1521,orcl.host2:1522"));
  }

  private static Stream<Arguments> normalizedServerAddressGroupArguments() {
    return Stream.of(
        argumentSet(
            "PostgreSQL shared non-default port",
            "jdbc:postgresql://pg.host1:15432,pg.host2:15432/pgdb",
            "pg.host1:15432,pg.host2:15432"),
        argumentSet(
            "PostgreSQL default ports",
            "jdbc:postgresql://PG.Host1,pg.Host2:5432/pgdb",
            "PG.Host1,pg.Host2"),
        argumentSet(
            "PostgreSQL IPv6 default ports",
            "jdbc:postgresql://[2001:db8::1],[2001:db8::2]/pgdb",
            "2001:db8::1,2001:db8::2"),
        argumentSet(
            "PostgreSQL mixed IPv6 ports",
            "jdbc:postgresql://[2001:db8::1],[2001:db8::2]:15432/pgdb",
            "[2001:db8::1]:5432,[2001:db8::2]:15432"),
        argumentSet(
            "MySQL address blocks on default ports",
            "jdbc:mysql:replication://address=(host=source.host)(port=3306),"
                + "address=(host=replica.host)/mydb",
            "source.host,replica.host"),
        argumentSet(
            "MariaDB shared non-default port",
            "jdbc:mariadb:failover://mdb.host1:13306,mdb.host2:13306/mdbdb",
            "mdb.host1:13306,mdb.host2:13306"),
        argumentSet(
            "SQL Server shared non-default port",
            "jdbc:sqlserver://primary.host:1444;failoverPartner=partner.host:1444",
            "primary.host:1444,partner.host:1444"),
        argumentSet(
            "SQL Server mixed port and named instance",
            "jdbc:sqlserver://Primary.Host\\PrimaryInstance;failoverPartner=Partner.Host:1444",
            "Primary.Host\\PrimaryInstance,Partner.Host:1444"),
        argumentSet(
            "Oracle shared non-default port",
            "jdbc:oracle:thin:@(description="
                + "(address=(protocol=tcp)(host=Orcl.Host1)(port=2521))"
                + "(address=(protocol=tcp)(host=orcl.Host2)(port=2521))"
                + "(connect_data=(service_name=orclsn)))",
            "Orcl.Host1:2521,orcl.Host2:2521"),
        argumentSet(
            "Oracle Easy Connect default ports",
            "jdbc:oracle:thin:@//orcl.host1,orcl.host2/orclsn",
            "orcl.host1,orcl.host2"),
        argumentSet(
            "Oracle Easy Connect shared non-default port",
            "jdbc:oracle:thin:@tcps://Orcl.Host1:2521,orcl.Host2:2521/orclsn",
            "Orcl.Host1:2521,orcl.Host2:2521"),
        argumentSet(
            "Oracle Easy Connect mixed IPv6 ports",
            "jdbc:oracle:thin:@//[2001:db8::1],[2001:db8::2]:2521/orclsn",
            "[2001:db8::1]:1521,[2001:db8::2]:2521"),
        argumentSet(
            "unknown database default keeps explicit ports",
            "jdbc:unknown://unknown.host1:1234,unknown.host2:1234/db",
            "unknown.host1:1234,unknown.host2:1234"),
        argumentSet(
            "unknown database address blocks become endpoints",
            "jdbc:unknown://address=(host=unknown.host1)(port=1234),"
                + "address=(host=unknown.host2)(port=1234)/db",
            "unknown.host1:1234,unknown.host2:1234"),
        argumentSet(
            "unknown database address blocks normalize IPv6 and zero-padded ports",
            "jdbc:unknown://address=(host=[::1])(port=01111)," + "address=(host=h2)(port=3306)/db",
            "[::1]:1111,h2:3306"),
        argumentSet(
            "PolarDB default ports",
            "jdbc:polardb://polardb.host1:1521,polardb.host2/db",
            "polardb.host1,polardb.host2"));
  }

  @ParameterizedTest
  @MethodSource("normalizedServerAddressGroupArguments")
  void normalizesServerAddressGroupPorts(String url, String expectedServerAddressGroup) {
    DbInfo dbInfo = parse(url, null);

    assertThat(dbInfo.getConfiguredServerTarget())
        .isEqualTo(ServerTarget.create(expectedServerAddressGroup, null));
  }

  private static Stream<Arguments> limitedServerAddressGroupArguments() {
    return Stream.of(
        argumentSet(
            "exactly five PostgreSQL endpoints",
            "jdbc:postgresql://h1,h2,h3,h4,h5/db",
            "h1,h2,h3,h4,h5"),
        argumentSet(
            "six PostgreSQL endpoints", "jdbc:postgresql://h1,h2,h3,h4,h5,h6/db", "h1,h2,h3,h4,h5"),
        argumentSet(
            "non-default MariaDB port after the fifth endpoint",
            "jdbc:mariadb:failover://h1,h2,h3,h4,h5,h6:13306/db",
            "h1:3306,h2:3306,h3:3306,h4:3306,h5:3306"),
        argumentSet(
            "six Oracle address blocks",
            "jdbc:oracle:thin:@(description=(address_list="
                + "(address=(host=h1)(port=1521))"
                + "(address=(host=h2)(port=1521))"
                + "(address=(host=h3)(port=1521))"
                + "(address=(host=h4)(port=1521))"
                + "(address=(host=h5)(port=1521))"
                + "(address=(host=h6)(port=1521)))"
                + "(connect_data=(service_name=orclsn)))",
            "h1,h2,h3,h4,h5"));
  }

  @ParameterizedTest
  @MethodSource("limitedServerAddressGroupArguments")
  void limitsServerAddressGroupAfterInspectingTheCompleteList(
      String url, String expectedServerAddressGroup) {
    assertThat(parse(url, null).getConfiguredServerTarget())
        .isEqualTo(ServerTarget.create(expectedServerAddressGroup, null));
  }

  @Test
  void invalidEndpointAfterTheFifthEndpointFailsClosed() {
    DbInfo dbInfo = parse("jdbc:postgresql://h1,h2,h3,h4,h5,unexpected=value/db", null);

    assertThat(dbInfo.getConfiguredServerTarget()).isNull();
  }

  @Test
  void invalidUnixSocketInServerAddressGroupFailsClosed() {
    assertThat(parseServerTargetGroup("/valid.sock,/invalid?sock", null)).isNull();
  }

  @Test
  void invalidExplicitPortsInServerAddressGroupFailClosed() {
    DbInfo dbInfo = parse("jdbc:unknown://h1:70000,h2:70000/db", null);

    assertThat(dbInfo.getConfiguredServerTarget()).isNull();
  }

  @ParameterizedTest
  @MethodSource("configuredOrderServerAddressGroupArguments")
  void preservesConfiguredServerAddressGroupOrder(String url, String expectedServerAddressGroup) {
    assertThat(parse(url, null).getConfiguredServerTarget())
        .isEqualTo(ServerTarget.create(expectedServerAddressGroup, null));
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("serverAddressGroupArguments")
  void testServerAddressGroupParsing(ParseTestArgument argument) {
    testVerifySystemSubtypeParsingOfUrl(argument);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "postgresql://pg.host/db|pg.host",
        "postgresql://pg.host1,pg.host2/db@corp.com|pg.host1,pg.host2",
        "postgresql://pg.host1,pg.host2/db?user=admin@corp.com&currentSchema=test,public"
            + "|pg.host1,pg.host2"
      })
  void authorityEndsAtPathDelimiterInValidUrls(String url, String authority) {
    assertThat(extractAuthority(url)).isEqualTo(authority);
  }

  @ParameterizedTest
  @ValueSource(strings = {"postgresql", "mysql", "mariadb:failover"})
  void recognizedUserInfoIsStrippedFromConfiguredTargets(String type) {
    String userInfo = "alice" + ':' + "test-secret" + '@';
    assertThat(
            parse("jdbc:" + type + "://" + userInfo + "h1,h2/db", null).getConfiguredServerTarget())
        .isEqualTo(ServerTarget.create("h1,h2", null));
  }

  @Test
  void recognizedAddressPropertiesAreStrippedFromConfiguredTargets() {
    String credentials = "(user=alice)(" + "password" + "=test-secret@,value)";
    String url =
        "jdbc:mariadb:failover://address=(host=h1)"
            + credentials
            + ",address=(host=h2)"
            + credentials
            + "/db";
    assertThat(parse(url, null).getConfiguredServerTarget())
        .isEqualTo(ServerTarget.create("h1,h2", null));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "sqlserver://h1",
        "microsoft:sqlserver://h1",
        "jtds:sqlserver://h1/db",
        "jtds:sybase://h1",
        "derby://h1/db",
        "datadirect:sqlserver://h1",
        "tibcosoftware:sqlserver://h1",
        "h2:tcp://h1",
        "h2:ssl://h1",
        "hsqldb:hsql://h1",
        "hsqldb:hsqls://h1",
        "hsqldb:http://h1",
        "hsqldb:https://h1"
      })
  void semicolonParametersDoNotChangeTargetCount(String connection) {
    String url = "jdbc:" + connection + ";property=a,b";
    assertThat(parse(url, null).getConfiguredServerTarget())
        .isEqualTo(ServerTarget.create("h1", null));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "sqlserver://h1,h2",
        "jtds:sybase://h1,h2",
        "derby://h1,h2/db",
        "datadirect:sqlserver://h1,h2",
        "tibcosoftware:sqlserver://h1,h2",
        "db2://h1:50000,h2:50001",
        "as400://h1:50000,h2:50001",
        "h2:tcp://h1,h2/db",
        "h2:ssl://h1,h2/db",
        "hsqldb:hsql://h1,h2",
        "hsqldb:hsqls://h1,h2",
        "hsqldb:http://h1,h2",
        "hsqldb:https://h1,h2",
        "informix-sqli://h1,h2/db",
        "oceanbase:oracle://h1,h2/db"
      })
  void semicolonMultiTargetDoesNotFallBackToFirstServer(String connection) {
    String url = "jdbc:" + connection + ";property=a,b";
    assertThat(parse(url, null).getConfiguredServerTarget()).isNull();
  }

  @ParameterizedTest
  @MethodSource("parserUrlForms")
  void multipleTargetsDisableFallbackDuringParserExecution(
      JdbcUrlParser parser, String url, String expectedAuthority) {
    ParseContext ctx = ParseContext.of("other", null);
    parser.parse(url, ctx);
    ctx.host("fallback.host");

    assertThat(ctx.system()).isNotNull();
    if (expectedAuthority != null && hasMultipleTargets(expectedAuthority)) {
      assertThat(ctx.toDbInfo().getConfiguredServerTarget())
          .isNotEqualTo(ServerTarget.create("fallback.host", null));
    }
  }

  private static Stream<Arguments> parserUrlForms() {
    return Stream.of(
        arguments(GenericUrlParser.INSTANCE, "other://h1,h2/db", "h1,h2"),
        arguments(ClickhouseUrlParser.INSTANCE, "clickhouse:http://h1,h2/db", "h1,h2"),
        arguments(LindormUrlParser.INSTANCE, "lindorm:table:url=http://h1,h2/db", "h1,h2"),
        arguments(MysqlUrlParser.INSTANCE, "mysql://h1,h2/db", "h1,h2"),
        arguments(
            OracleUrlParser.INSTANCE, "oracle:thin:@ldap://h1:389/cn=oraclecontext", "h1:389"),
        arguments(PolardbUrlParser.INSTANCE, "polardb://h1,h2/db", "h1,h2"),
        arguments(PostgresqlUrlParser.INSTANCE, "postgresql://h1,h2/db", "h1,h2"),
        arguments(SapUrlParser.INSTANCE, "sap://h1,h2/db", "h1,h2"),
        arguments(SqliteUrlParser.INSTANCE, "sqlite:file:db", null),
        arguments(Db2UrlParser.INSTANCE, "db2://h1:50000;user=a,b", "h1:50000"),
        arguments(Db2UrlParser.INSTANCE, "as400://h1:50000;user=a,b", "h1:50000"),
        arguments(InformixSqliUrlParser.INSTANCE, "informix-sqli://h1;user=a,b", "h1"),
        arguments(InformixDirectUrlParser.INSTANCE, "informix-direct://db;user=a,b", "db"),
        arguments(OceanbaseUrlParser.INSTANCE, "oceanbase:oracle://h1;user=a,b", "h1"),
        arguments(OceanbaseUrlParser.INSTANCE, "oceanbase://h1;user=a,b", "h1;user=a,b"),
        arguments(
            MysqlUrlParser.INSTANCE,
            "mariadb:failover://user:pw;extra@h1,h2/db",
            "user:pw;extra@h1,h2"));
  }

  @Test
  void mariaDbSemicolonUserInfoDoesNotFallbackForRejectedFailoverGroup() {
    String userInfo = "user:pw;extra@";
    String url = "jdbc:mariadb:failover://" + userInfo + "h1,unexpected=value/db";

    assertThat(parse(url, null).getConfiguredServerTarget()).isNull();
  }

  private static void testVerifySystemSubtypeParsingOfUrl(ParseTestArgument argument) {
    DbInfo info = parse(argument.url, argument.properties);
    DbInfo expected = argument.dbInfo;
    assertThat(info.getDbSystemName()).isEqualTo(expected.getDbSystemName());
    assertThat(info.getConfiguredServerTarget()).isEqualTo(expected.getConfiguredServerTarget());
    assertThat(info.getDbNamespace()).isEqualTo(expected.getDbNamespace());
    assertThat(info).isEqualTo(expected);
  }

  static class ParseTestArgument {
    final String url;
    final Properties properties;
    final DbInfo dbInfo;

    ParseTestArgument(ParseTestArgumentBuilder builder) {
      this.url = builder.url;
      this.properties = builder.properties;

      ServerTarget configuredServerTarget;
      if (builder.noConfiguredTarget || builder.multiTarget) {
        configuredServerTarget = null;
      } else if (builder.configuredServerTarget != null) {
        configuredServerTarget = builder.configuredServerTarget;
      } else if (builder.serverAddressGroup == null && builder.host == null) {
        configuredServerTarget = null;
      } else if (builder.serverAddressGroup != null) {
        configuredServerTarget = ServerTarget.create(builder.serverAddressGroup, null);
      } else {
        configuredServerTarget = ServerTarget.create(builder.host, builder.port);
      }

      this.dbInfo =
          DbInfo.builder()
              .dbSystemName(builder.system)
              .dbNamespace(builder.namespace)
              .configuredServerTarget(configuredServerTarget)
              .build();
    }

    private ParseTestArgument(String url, Properties properties, DbInfo dbInfo) {
      this.url = url;
      this.properties = properties;
      this.dbInfo = dbInfo;
    }

    private ParseTestArgument withoutConfiguredDefaultPort(int defaultPort) {
      ServerTarget target = dbInfo.getConfiguredServerTarget();
      if (target == null || !Integer.valueOf(defaultPort).equals(target.getPort())) {
        return this;
      }
      return new ParseTestArgument(
          url,
          properties,
          dbInfo.toBuilder()
              .configuredServerTarget(ServerTarget.create(target.getAddress(), null))
              .build());
    }

    @Override
    public String toString() {
      return dbInfo.getDbSystemName() + " parsing of " + url;
    }
  }

  static class ParseTestArgumentBuilder {
    final String url;
    Properties properties;
    String system;
    String host;
    Integer port;
    String namespace;
    String serverAddressGroup;
    ServerTarget configuredServerTarget;
    boolean multiTarget;
    boolean noConfiguredTarget;

    ParseTestArgumentBuilder(String url) {
      this.url = url;
    }

    ParseTestArgumentBuilder setProperties(Properties properties) {
      this.properties = properties;
      return this;
    }

    ParseTestArgumentBuilder setSystem(String system) {
      this.system = system;
      return this;
    }

    ParseTestArgumentBuilder setHost(String host) {
      this.host = host;
      return this;
    }

    ParseTestArgumentBuilder setPort(Integer port) {
      this.port = port;
      return this;
    }

    ParseTestArgumentBuilder setNamespace(String namespace) {
      this.namespace = namespace;
      return this;
    }

    ParseTestArgumentBuilder setServerAddressGroup(String serverAddressGroup) {
      this.serverAddressGroup = serverAddressGroup;
      return this;
    }

    ParseTestArgumentBuilder setConfiguredServerTarget(String address, Integer port) {
      this.configuredServerTarget = ServerTarget.create(address, port);
      return this;
    }

    ParseTestArgumentBuilder setMultiTarget() {
      this.multiTarget = true;
      return this;
    }

    ParseTestArgumentBuilder setNoConfiguredTarget() {
      this.noConfiguredTarget = true;
      return this;
    }

    ParseTestArgument build() {
      return new ParseTestArgument(this);
    }
  }

  private static ParseTestArgumentBuilder arg(String url) {
    return new ParseTestArgumentBuilder(url);
  }

  static Stream<Arguments> args(ParseTestArgument... testArguments) {
    List<Arguments> list = new ArrayList<>();
    for (ParseTestArgument arg : testArguments) {
      list.add(arguments(arg));
    }
    return list.stream();
  }

  private static Stream<Arguments> argsWithDefaultPort(
      int defaultPort, ParseTestArgument... testArguments) {
    List<Arguments> list = new ArrayList<>();
    for (ParseTestArgument arg : testArguments) {
      list.add(arguments(arg.withoutConfiguredDefaultPort(defaultPort)));
    }
    return list.stream();
  }
}
