/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.benchmark.webflux.reactor;

import io.micrometer.context.ContextRegistry;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Hooks;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@SpringBootApplication
public class ReactorComparisonApplication {
  private static final String REQUEST_ID_KEY = "benchmark.request-id";
  private static final ThreadLocal<String> REQUEST_ID = new ThreadLocal<>();

  public static void main(String[] args) {
    ContextRegistry.getInstance().registerThreadLocalAccessor(REQUEST_ID_KEY, REQUEST_ID);
    if (Boolean.getBoolean("benchmark.reactor.automatic")) {
      Hooks.enableAutomaticContextPropagation();
    }
    SpringApplication.run(ReactorComparisonApplication.class, args);
  }

  @RestController
  static class Owners {
    private final DatabaseClient database;

    Owners(DatabaseClient database) {
      this.database = database;
    }

    @GetMapping("/owners/{id}")
    Mono<Owner> owner(@PathVariable("id") int id) {
      return database
          .sql(
              "SELECT id, first_name, last_name, address, city, telephone FROM owners WHERE id = :id")
          .bind("id", id)
          .map((row, metadata) ->
              new Owner(
                  row.get("id", Integer.class),
                  row.get("first_name", String.class),
                  row.get("last_name", String.class),
                  row.get("address", String.class),
                  row.get("city", String.class),
                  row.get("telephone", String.class)))
          .one();
    }

    @GetMapping("/reactor/owner")
    Mono<Response> ownerWithContext(@RequestHeader("X-Request-Id") String requestId) {
      return read(requestId, false);
    }

    @GetMapping("/reactor/probe")
    Mono<Response> probe(@RequestHeader("X-Request-Id") String requestId) {
      return read(requestId, true);
    }

    private Mono<Response> read(String requestId, boolean probe) {
      return owner(1)
          .publishOn(Schedulers.parallel())
          .flatMap(owner ->
              Mono.deferContextual(context ->
                  Mono.just(
                      new Response(
                          owner,
                          context.get(REQUEST_ID_KEY),
                          REQUEST_ID.get(),
                          probe && agentHookInstalled()))))
          .contextWrite(context -> context.put(REQUEST_ID_KEY, requestId));
    }
  }

  private static boolean agentHookInstalled() {
    try {
      // Reactor does not expose its registered operator hooks through a public API.
      var method = Hooks.class.getDeclaredMethod("getOnEachOperatorHooks");
      method.setAccessible(true);
      return ((Map<?, ?>) method.invoke(null))
          .keySet().stream()
              .anyMatch(key -> key.toString().endsWith(".reactor.v3_1.TracingSubscriber"));
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("Cannot inspect Reactor operator hooks", e);
    }
  }

  record Owner(
      int id, String firstName, String lastName, String address, String city, String telephone) {}

  record Response(Owner owner, String requestId, String threadLocal, boolean agentHook) {}
}
