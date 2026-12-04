/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.smoketest.appserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.opentelemetry.smoketest.ResourceMapping;
import io.opentelemetry.smoketest.SmokeTestOptions;
import io.opentelemetry.smoketest.TargetWaitStrategy;
import java.time.Duration;
import org.junit.jupiter.api.Test;

abstract class JettySmokeTest extends AppServerTest {
  private static final String SNIPPET = "<script>console.log(hi)</script>";

  @Test
  void jspInjectionSurvivesForwardAndRawAsyncReset() {
    assumeTrue(serverVersion.startsWith("10.") || serverVersion.startsWith("11."));
    String expected =
        "\n\n<html>\n"
            + "  <head>"
            + SNIPPET
            + "\n"
            + "    <title>Successful JSP test</title>\n"
            + "  </head>\n"
            + "  <body>\n"
            + "    This JSP demonstrates that Otel instrumentation agent does not break JSP compilation and loading.\n"
            + "  </body>\n"
            + "</html>\n";
    for (String scenario : new String[] {"forward", "async-reset"}) {
      var response = client().get("/app/jsp?snippetScenario=" + scenario).aggregate().join();
      assertThat(response.status().code()).isEqualTo(200);
      assertThat(response.contentUtf8().replace("\r\n", "\n")).isEqualTo(expected);
      long length = response.headers().contentLength();
      if (length >= 0) {
        assertThat(length).isEqualTo(response.content().length());
      }
    }
    testing.waitForTraces(2);
  }

  @Test
  void errorDispatchReplacesSnippetResponse() {
    assumeTrue(serverVersion.startsWith("10.") || serverVersion.startsWith("11."));
    var response = client().get("/app/jsp?snippetScenario=error").aggregate().join();
    assertThat(response.status().code()).isEqualTo(500);
    assertThat(response.headers().get("X-Snippet-Dispatcher")).isEqualTo("ERROR");
    assertThat(response.contentUtf8())
        .isEqualTo("<html><head>" + SNIPPET + "</head><body>Error page</body></html>");
    assertThat(response.headers().contentLength()).isEqualTo(response.content().length());
    testing.waitForTraces(1);
  }

  @Test
  void rawSameLengthDeclarationSurvivesReset() {
    assumeTrue(serverVersion.startsWith("10.") || serverVersion.startsWith("11."));
    var response =
        client()
            .get("/app/jsp?snippetScenario=same-length-reset&snippetLength=" + SNIPPET.length())
            .aggregate()
            .join();
    assertThat(response.status().code()).isEqualTo(200);
    assertThat(response.contentUtf8())
        .isEqualTo("Replacement body without a head tag, but with its own Content-Length.");
    assertThat(response.headers().contentLength()).isEqualTo(response.content().length());
    testing.waitForTraces(1);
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
