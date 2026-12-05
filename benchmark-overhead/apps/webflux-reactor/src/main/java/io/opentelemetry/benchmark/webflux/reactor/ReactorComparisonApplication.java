/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.benchmark.webflux.reactor;

import io.micrometer.context.ContextRegistry;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.http.HttpStatus;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Hooks;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@SpringBootApplication
public class ReactorComparisonApplication {
  private static final String CONTEXT_KEY = "benchmark.context";
  private static final ThreadLocal<String> CONTEXT = new ThreadLocal<>();

  public static void main(String[] args) {
    ContextRegistry.getInstance().registerThreadLocalAccessor(CONTEXT_KEY, CONTEXT);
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
          .one()
          .switchIfEmpty(Mono.error(() -> new ResponseStatusException(HttpStatus.NOT_FOUND)));
    }

    @GetMapping("/reactor/owner")
    Mono<Owner> ownerWithContext() {
      return owner(1)
          .publishOn(Schedulers.parallel())
          .contextWrite(context -> context.put(CONTEXT_KEY, "owner"));
    }
  }

  record Owner(
      int id, String firstName, String lastName, String address, String city, String telephone) {}
}
