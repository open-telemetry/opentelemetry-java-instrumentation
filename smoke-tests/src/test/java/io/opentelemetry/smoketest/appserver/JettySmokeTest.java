/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.smoketest.appserver;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.smoketest.ResourceMapping;
import io.opentelemetry.smoketest.SmokeTestOptions;
import io.opentelemetry.smoketest.TargetWaitStrategy;
import io.opentelemetry.testing.internal.armeria.common.AggregatedHttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

abstract class JettySmokeTest extends AppServerTest {

  @Test
  void jspInjectionSurvivesForwardAndRawAsyncReset() {
    Assumptions.assumeTrue(serverVersion.startsWith("10.") || serverVersion.startsWith("11."));

    assertJspScenario("stream-forward");
    assertJspScenario("async-reset");

    testing.waitForTraces(2);
  }

  @Test
  void errorDispatchReplacesSnippetResponse() {
    Assumptions.assumeTrue(serverVersion.startsWith("10.") || serverVersion.startsWith("11."));

    var response = client().get("/app/jsp?snippetScenario=error-dispatch").aggregate().join();
    byte[] payload = response.content().array();
    String body = new String(payload, UTF_8);
    String snippet = "<script>console.log(hi)</script>";
    String expected =
        "<!doctype html>\n"
            + "<html>\n"
            + "  <head>"
            + snippet
            + "\n"
            + "    <title>Error page</title>\n"
            + "  </head>\n"
            + "  <body>Error page</body>\n"
            + "</html>\n";

    assertThat(response.status().code()).isEqualTo(500);
    assertThat(response.headers().get("X-Snippet-Scenario")).isEqualTo("error-dispatch");
    assertThat(response.headers().get("X-Snippet-Dispatcher")).isEqualTo("ERROR");
    assertThat(response.headers().get("X-Snippet-Source-Content-Length")).isEqualTo("1032");
    assertThat(response.headers().get("X-Snippet-Source-Committed")).isEqualTo("false");
    assertThat(body).isEqualTo(expected);
    assertThat(body).containsOnlyOnce(snippet);
    long contentLength = response.headers().contentLength();
    if (contentLength >= 0) {
      assertThat(contentLength).isEqualTo(payload.length);
    }

    testing.waitForTraces(1);
  }

  @Test
  void cachedWriterRejectsStreamAfterRawAsyncReset() {
    Assumptions.assumeTrue(serverVersion.startsWith("10.") || serverVersion.startsWith("11."));

    var response = assertAsyncResetScenario("async-reset-stream");
    assertThat(response.headers().get("X-Snippet-Writer-Rejected")).isEqualTo("true");
    testing.waitForTraces(1);
  }

  @Test
  void cachedWriterReacquiresChangedEncodingAfterRawAsyncReset() {
    Assumptions.assumeTrue(serverVersion.startsWith("10.") || serverVersion.startsWith("11."));

    var response = assertAsyncResetScenario("async-reset-writer");
    assertThat(response.headers().get("X-Snippet-Native-Writer-Changed")).isEqualTo("true");
    assertThat(response.headers().get("X-Snippet-Writer-Reused")).isEqualTo("true");
    testing.waitForTraces(1);
  }

  private AggregatedHttpResponse assertAsyncResetScenario(String scenario) {
    var response = client().get("/app/jsp?snippetScenario=" + scenario).aggregate().join();
    byte[] payload = response.content().array();
    String body = new String(payload, UTF_8);
    String snippet = "<script>console.log(hi)</script>";

    assertThat(response.status().code()).isEqualTo(200);
    assertThat(response.headers().get("X-Snippet-Scenario")).isEqualTo(scenario);
    assertThat(response.headers().get("X-Snippet-Source-Content-Length")).isEqualTo("1032");
    assertThat(response.headers().get("X-Snippet-Source-Committed")).isEqualTo("false");
    assertThat(body)
        .isEqualTo("<html><head>" + snippet + "</head><body>Replacement café</body></html>");
    assertThat(body).containsOnlyOnce(snippet);
    assertThat(response.headers().contentLength()).isEqualTo(payload.length);
    return response;
  }

  private void assertJspScenario(String scenario) {
    var response = client().get("/app/jsp?snippetScenario=" + scenario).aggregate().join();
    String jspBody =
        "\n\n<html>\n"
            + "  <head>\n"
            + "    <title>Successful JSP test</title>\n"
            + "  </head>\n"
            + "  <body>\n"
            + "    This JSP demonstrates that Otel instrumentation agent does not break JSP compilation and loading.\n"
            + "  </body>\n"
            + "</html>\n";
    String snippet = "<script>console.log(hi)</script>";
    String expected = jspBody.replace("<head>", "<head>" + snippet);
    byte[] payload = response.content().array();
    String body = new String(payload, UTF_8).replace("\r\n", "\n");

    assertThat(response.status().code()).isEqualTo(200);
    assertThat(response.headers().get("X-Snippet-Scenario")).isEqualTo(scenario);
    assertThat(body).isEqualTo(expected);
    assertThat(body).containsOnlyOnce(snippet);
    if (!isWindows) {
      assertThat(jspBody.getBytes(UTF_8)).hasSize(196);
      assertThat(payload).hasSize(228);
    }
    long contentLength = response.headers().contentLength();
    if (contentLength >= 0) {
      assertThat(contentLength).isEqualTo(payload.length);
    }
  }

  @Override
  protected void configure(SmokeTestOptions<AppServerImage> options) {
    configureOptions(options);
    String version = getClass().getAnnotation(AppServer.class).version();
    if (version.startsWith("10.") || version.startsWith("11.")) {
      String servletVersion = version.startsWith("10.") ? "3.0" : "5.0";
      options.extraResources(
          ResourceMapping.of(
              "servlet/servlet-" + servletVersion + ".war", "/base/webapps/app.war"));
    }
  }

  static SmokeTestOptions<AppServerImage> configureOptions(
      SmokeTestOptions<AppServerImage> options) {
    return options
        .image(
            appServerImage(
                "ghcr.io/open-telemetry/opentelemetry-java-instrumentation/smoke-test-servlet-jetty"))
        .waitStrategy(new TargetWaitStrategy.Log(Duration.ofMinutes(1), ".*Started Server.*"));
  }

  @AppServer(version = "9.4.58", jdk = "8", inLimitedMatrix = true)
  static class Jetty9Jdk8 extends JettySmokeTest {}

  @AppServer(version = "9.4.58", jdk = "8-openj9")
  static class Jetty9Jdk8Openj9 extends JettySmokeTest {}

  @AppServer(version = "9.4.58", jdk = "11")
  static class Jetty9Jdk11 extends JettySmokeTest {}

  @AppServer(version = "9.4.58", jdk = "11-openj9")
  static class Jetty9Jdk11Openj9 extends JettySmokeTest {}

  @AppServer(version = "9.4.58", jdk = "17")
  static class Jetty9Jdk17 extends JettySmokeTest {}

  @AppServer(version = "9.4.58", jdk = "17-openj9")
  static class Jetty9Jdk17Openj9 extends JettySmokeTest {}

  @AppServer(version = "9.4.58", jdk = "21")
  static class Jetty9Jdk21 extends JettySmokeTest {}

  @AppServer(version = "9.4.58", jdk = "21-openj9")
  static class Jetty9Jdk21Openj9 extends JettySmokeTest {}

  @AppServer(version = "9.4.58", jdk = "25")
  static class Jetty9Jdk25 extends JettySmokeTest {}

  @AppServer(version = "9.4.58", jdk = "25-openj9")
  static class Jetty9Jdk25Openj9 extends JettySmokeTest {}

  @AppServer(version = "9.4.58", jdk = "27")
  static class Jetty9Jdk27 extends JettySmokeTest {}

  @AppServer(version = "9.4.58", jdk = "27-openj9")
  static class Jetty9Jdk27Openj9 extends JettySmokeTest {}

  @AppServer(version = "10.0.26", jdk = "11", inLimitedMatrix = true)
  static class Jetty10Jdk11 extends JettySmokeTest {}

  @AppServer(version = "10.0.26", jdk = "11-openj9")
  static class Jetty10Jdk11Openj9 extends JettySmokeTest {}

  @AppServer(version = "10.0.26", jdk = "17")
  static class Jetty10Jdk17 extends JettySmokeTest {}

  @AppServer(version = "10.0.26", jdk = "17-openj9")
  static class Jetty10Jdk17Openj9 extends JettySmokeTest {}

  @AppServer(version = "10.0.26", jdk = "21")
  static class Jetty10Jdk21 extends JettySmokeTest {}

  @AppServer(version = "10.0.26", jdk = "21-openj9")
  static class Jetty10Jdk21Openj9 extends JettySmokeTest {}

  @AppServer(version = "10.0.26", jdk = "25")
  static class Jetty10Jdk25 extends JettySmokeTest {}

  @AppServer(version = "10.0.26", jdk = "25-openj9")
  static class Jetty10Jdk25Openj9 extends JettySmokeTest {}

  @AppServer(version = "10.0.26", jdk = "27")
  static class Jetty10Jdk27 extends JettySmokeTest {}

  @AppServer(version = "10.0.26", jdk = "27-openj9")
  static class Jetty10Jdk27Openj9 extends JettySmokeTest {}

  @AppServer(version = "11.0.26", jdk = "11", inLimitedMatrix = true)
  static class Jetty11Jdk11 extends JettySmokeTest {}

  @AppServer(version = "11.0.26", jdk = "11-openj9")
  static class Jetty11Jdk11Openj9 extends JettySmokeTest {}

  @AppServer(version = "11.0.26", jdk = "17")
  static class Jetty11Jdk17 extends JettySmokeTest {}

  @AppServer(version = "11.0.26", jdk = "17-openj9")
  static class Jetty11Jdk17Openj9 extends JettySmokeTest {}

  @AppServer(version = "11.0.26", jdk = "21")
  static class Jetty11Jdk21 extends JettySmokeTest {}

  @AppServer(version = "11.0.26", jdk = "21-openj9")
  static class Jetty11Jdk21Openj9 extends JettySmokeTest {}

  @AppServer(version = "11.0.26", jdk = "25")
  static class Jetty11Jdk25 extends JettySmokeTest {}

  @AppServer(version = "11.0.26", jdk = "25-openj9")
  static class Jetty11Jdk25Openj9 extends JettySmokeTest {}

  @AppServer(version = "11.0.26", jdk = "27")
  static class Jetty11Jdk27 extends JettySmokeTest {}

  @AppServer(version = "11.0.26", jdk = "27-openj9")
  static class Jetty11Jdk27Openj9 extends JettySmokeTest {}

  @AppServer(version = "12.0.28", jdk = "17", inLimitedMatrix = true)
  static class Jetty12Jdk17 extends JettySmokeTest {}

  @AppServer(version = "12.0.28", jdk = "17-openj9")
  static class Jetty12Jdk17Openj9 extends JettySmokeTest {}

  @AppServer(version = "12.0.28", jdk = "21")
  static class Jetty12Jdk21 extends JettySmokeTest {}

  @AppServer(version = "12.0.28", jdk = "21-openj9")
  static class Jetty12Jdk21Openj9 extends JettySmokeTest {}

  @AppServer(version = "12.0.28", jdk = "25")
  static class Jetty12Jdk25 extends JettySmokeTest {}

  @AppServer(version = "12.0.28", jdk = "25-openj9")
  static class Jetty12Jdk25Openj9 extends JettySmokeTest {}

  @AppServer(version = "12.0.28", jdk = "27", inLimitedMatrix = true)
  static class Jetty12Jdk27 extends JettySmokeTest {}

  @AppServer(version = "12.0.28", jdk = "27-openj9")
  static class Jetty12Jdk27Openj9 extends JettySmokeTest {}
}
