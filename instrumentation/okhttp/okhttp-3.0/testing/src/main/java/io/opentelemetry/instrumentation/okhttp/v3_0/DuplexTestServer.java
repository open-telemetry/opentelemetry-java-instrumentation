/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.okhttp.v3_0;

import io.opentelemetry.testing.internal.armeria.common.HttpResponse;
import io.opentelemetry.testing.internal.armeria.common.HttpResponseWriter;
import io.opentelemetry.testing.internal.armeria.common.HttpStatus;
import io.opentelemetry.testing.internal.armeria.common.ResponseHeaders;
import io.opentelemetry.testing.internal.armeria.server.ServerBuilder;
import io.opentelemetry.testing.internal.armeria.testing.junit5.server.ServerExtension;
import java.util.concurrent.CompletableFuture;

public class DuplexTestServer extends ServerExtension {
  private final CompletableFuture<String> requestBody = new CompletableFuture<>();

  @Override
  protected void configure(ServerBuilder builder) {
    builder
        .http(0)
        .service(
            "/duplex",
            (ctx, request) -> {
              HttpResponseWriter response = HttpResponse.streaming();
              request
                  .aggregate()
                  .whenComplete((aggregated, error) -> {
                    if (error != null) {
                      requestBody.completeExceptionally(error);
                      response.close(error);
                    } else {
                      requestBody.complete(aggregated.contentUtf8());
                      response.close();
                    }
                  });
              response.write(ResponseHeaders.of(HttpStatus.OK));
              return response;
            });
  }

  public String url() {
    return "http://localhost:" + httpPort() + "/duplex";
  }

  public CompletableFuture<String> requestBody() {
    return requestBody;
  }
}
