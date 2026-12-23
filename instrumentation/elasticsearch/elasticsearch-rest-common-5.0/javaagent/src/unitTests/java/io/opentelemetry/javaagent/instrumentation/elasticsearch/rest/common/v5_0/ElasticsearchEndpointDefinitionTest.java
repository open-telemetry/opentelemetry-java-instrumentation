/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.elasticsearch.rest.common.v5_0;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class ElasticsearchEndpointDefinitionTest {

  @Test
  void testBuildRegexPattern() {
    Pattern pattern =
        ElasticsearchEndpointDefinition.EndpointPattern.buildRegexPattern(
            "/_nodes/{node_id}/shutdown");
    assertThat(pattern.pattern()).isEqualTo("^/_nodes/(?<node0id>[^/]+)/shutdown$");

    pattern =
        ElasticsearchEndpointDefinition.EndpointPattern.buildRegexPattern(
            "/_snapshot/{repository}/{snapshot}/_mount");
    assertThat(pattern.pattern())
        .isEqualTo("^/_snapshot/(?<repository>[^/]+)/(?<snapshot>[^/]+)/_mount$");

    pattern =
        ElasticsearchEndpointDefinition.EndpointPattern.buildRegexPattern(
            "/_security/profile/_suggest");
    assertThat(pattern.pattern()).isEqualTo("^/_security/profile/_suggest$");

    pattern =
        ElasticsearchEndpointDefinition.EndpointPattern.buildRegexPattern(
            "/_application/search_application/{name}");
    assertThat(pattern.pattern()).isEqualTo("^/_application/search_application/(?<name>[^/]+)$");

    pattern = ElasticsearchEndpointDefinition.EndpointPattern.buildRegexPattern("/");
    assertThat(pattern.pattern()).isEqualTo("^/$");
  }
}
