/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.service.internal;

import static io.opentelemetry.semconv.incubating.ServerIncubatingAttributes.SERVER_SERVICE_NAME;
import static io.opentelemetry.semconv.incubating.ServerIncubatingAttributes.SERVER_SERVICE_NAMESPACE;
import static java.util.Arrays.asList;
import static java.util.Collections.emptyList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.api.config.DeclarativeConfigProperties;
import io.opentelemetry.api.incubator.ExtendedOpenTelemetry;
import java.util.List;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class ServiceMappingResolverTest {
  // resolver with a rich set of mappings exercising name, namespace, and specificity
  private static final ServiceMappingResolver resolver =
      createResolver(
          mapping("example.com", "baseSvc", "baseNs"),
          mapping("example.com:8080", "portSvc", null),
          mapping("example.com:8080/api", null, "apiNs"),
          mapping("1.2.3.4", "ipSvc", "ipNs"),
          mapping("1.2.3.4/api", "ipApiSvc", null),
          mapping("1.2.3.4:8080/api", "ipPortApi", "ipPortApiNs"),
          mapping("[::1]:8080", "ipv6PortSvc", null),
          mapping("nsonly.com", null, "nsOnly"));

  @ParameterizedTest
  @MethodSource("resolutionCases")
  void shouldResolve(
      String host,
      @Nullable Integer port,
      @Nullable String path,
      @Nullable String expectedName,
      @Nullable String expectedNamespace) {
    AttributesBuilder attrs = Attributes.builder();
    resolver.resolve(host, port, () -> path, attrs::put);
    Attributes result = attrs.build();

    assertName(expectedName, result);
    assertNamespace(expectedNamespace, result);
  }

  private static Stream<Arguments> resolutionCases() {
    return Stream.of(
        argumentSet(
            "host-only mapping supplies both name and namespace",
            "example.com",
            null,
            null,
            "baseSvc",
            "baseNs"),
        argumentSet(
            "host and port mapping wins without inheriting the host-only namespace",
            "example.com",
            8080,
            null,
            "portSvc",
            null),
        argumentSet(
            "most specific path mapping wins without inheriting a service name",
            "example.com",
            8080,
            "/api",
            null,
            "apiNs"),
        argumentSet(
            "non-matching port falls back to host-only mapping",
            "example.com",
            9090,
            null,
            "baseSvc",
            "baseNs"),
        argumentSet(
            "non-matching path falls back to host and port mapping",
            "example.com",
            8080,
            "/other",
            "portSvc",
            null),
        argumentSet("unknown host produces no attributes", "unknown.com", null, null, null, null),
        argumentSet(
            "namespace-only mapping does not supply a service name",
            "nsonly.com",
            null,
            null,
            null,
            "nsOnly"),
        argumentSet(
            "path-only mapping matches when no port is supplied",
            "1.2.3.4",
            null,
            "/api",
            "ipApiSvc",
            null),
        argumentSet(
            "host port and path mapping is the most specific IP match",
            "1.2.3.4",
            8080,
            "/api",
            "ipPortApi",
            "ipPortApiNs"),
        argumentSet(
            "missing path and no port-only mapping fall back to host-only mapping",
            "1.2.3.4",
            8080,
            null,
            "ipSvc",
            "ipNs"),
        argumentSet(
            "path-only mapping rejects a supplied port and falls back to host-only mapping",
            "1.2.3.4",
            9000,
            "/api",
            "ipSvc",
            "ipNs"),
        argumentSet(
            "bracketed IPv6 mapping matches the unbracketed address and port",
            "::1",
            8080,
            null,
            "ipv6PortSvc",
            null),
        argumentSet(
            "non-matching IPv6 port has no host-only fallback",
            "::1",
            9090,
            null,
            null,
            null));
  }

  @Test
  void emptyWhenNoMappings() {
    ServiceMappingResolver empty = createResolver();
    assertThat(empty.isEmpty()).isTrue();
  }

  @Test
  void nonEmptyWithValidMapping() {
    assertThat(resolver.isEmpty()).isFalse();
  }

  @Test
  void configuredTargetDoesNotAlsoMatchItsFirstHost() {
    String target = "node1:6379,node2:6380";
    ServiceMappingResolver r = createResolver(mapping(target, "cluster", null));
    assertThat(r.isEmpty()).isFalse();

    AttributesBuilder attrs = Attributes.builder();
    r.resolve(target, null, () -> null, attrs::put);
    assertName("cluster", attrs.build());

    attrs = Attributes.builder();
    r.resolve("node1", 6379, () -> null, attrs::put);
    assertThat(attrs.build().asMap()).isEmpty();
  }

  @Test
  void firstDuplicateMappingWins() {
    ServiceMappingResolver r =
        createResolver(
            mapping("example.com", "first", null), mapping("example.com", "second", null));

    AttributesBuilder attrs = Attributes.builder();
    r.resolve("example.com", null, () -> null, attrs::put);

    assertName("first", attrs.build());
  }

  @Test
  void exactTargetMatchTakesPriorityOverHostPortAndPathMatches() {
    ServiceMappingResolver r =
        createResolver(
            mapping("example.com:8080/api", "exact", null),
            mapping("example.com:8080", "port", null),
            mapping("example.com/api", "path", null));

    AttributesBuilder attrs = Attributes.builder();
    r.resolve("example.com:8080/api", null, () -> null, attrs::put);

    assertName("exact", attrs.build());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "oracle:thin:@(description=(address=(host=h1))(address=(host=h2)))",
        "oracle:thin:@(DESCRIPTION=(ADDRESS = (HOST=h1))(ADDRESS = (HOST=h2)))"
      })
  void oracleDescriptorDoesNotAlsoMatchParsedHost(String target) {
    ServiceMappingResolver r = createResolver(mapping(target, "cluster", null));

    AttributesBuilder attrs = Attributes.builder();
    r.resolve(target, null, () -> null, attrs::put);
    assertName("cluster", attrs.build());

    attrs = Attributes.builder();
    r.resolve("oracle", null, () -> null, attrs::put);
    assertThat(attrs.build().asMap()).isEmpty();
  }

  @Test
  void commaInPathStillUsesHostAndPathMatching() {
    ServiceMappingResolver r = createResolver(mapping("example.com/api,v2", "versionedApi", null));

    AttributesBuilder attrs = Attributes.builder();
    r.resolve("example.com", null, () -> "/api,v2", attrs::put);

    assertName("versionedApi", attrs.build());
  }

  @Test
  void shouldSkipEntryWithNullTarget() {
    ServiceMappingResolver r =
        createResolver(mapping(null, "svc", null), mapping("valid.com", "validSvc", null));

    // null-target entry is skipped, but resolver is not empty due to the valid entry
    assertThat(r.isEmpty()).isFalse();

    AttributesBuilder attrs = Attributes.builder();
    r.resolve("valid.com", null, () -> null, attrs::put);
    assertName("validSvc", attrs.build());
  }

  @Test
  void shouldSkipEntryWithNullNameAndNamespace() {
    ServiceMappingResolver r =
        createResolver(mapping("invalid.com", null, null), mapping("valid.com", "svc", "ns"));

    // invalid.com entry is skipped — resolving it yields no attributes
    AttributesBuilder attrs = Attributes.builder();
    r.resolve("invalid.com", null, () -> null, attrs::put);
    assertThat(attrs.build().asMap()).isEmpty();

    // valid entry still works
    attrs = Attributes.builder();
    r.resolve("valid.com", null, () -> null, attrs::put);
    assertName("svc", attrs.build());
    assertNamespace("ns", attrs.build());
  }

  private static void assertName(@Nullable String expected, Attributes attrs) {
    if (expected != null) {
      assertThat(attrs.get(SERVER_SERVICE_NAME)).isEqualTo(expected);
    } else {
      assertThat(attrs.get(SERVER_SERVICE_NAME)).isNull();
    }
  }

  private static void assertNamespace(@Nullable String expected, Attributes attrs) {
    if (expected != null) {
      assertThat(attrs.get(SERVER_SERVICE_NAMESPACE)).isEqualTo(expected);
    } else {
      assertThat(attrs.get(SERVER_SERVICE_NAMESPACE)).isNull();
    }
  }

  private static ServiceMappingResolver createResolver(DeclarativeConfigProperties... entries) {
    return new ServiceMappingResolver(createOpenTelemetry(entries));
  }

  private static ExtendedOpenTelemetry createOpenTelemetry(DeclarativeConfigProperties... entries) {
    ExtendedOpenTelemetry otel = mock(ExtendedOpenTelemetry.class);
    DeclarativeConfigProperties commonConfig = mock(DeclarativeConfigProperties.class);
    when(otel.getInstrumentationConfig("common")).thenReturn(commonConfig);

    List<DeclarativeConfigProperties> entryList = asList(entries);
    when(commonConfig.getStructuredList("server_service_mapping", emptyList()))
        .thenReturn(entryList);

    return otel;
  }

  private static DeclarativeConfigProperties mapping(
      @Nullable String target, @Nullable String serviceName, @Nullable String serviceNamespace) {
    DeclarativeConfigProperties props = mock(DeclarativeConfigProperties.class);
    when(props.getString("target")).thenReturn(target);
    when(props.getString("service_name")).thenReturn(serviceName);
    when(props.getString("service_namespace")).thenReturn(serviceNamespace);
    return props;
  }
}
