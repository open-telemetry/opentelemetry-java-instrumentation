/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.config;

import java.util.List;

public final class LoadBenchmarkRegistry {
  private static final List<LoadBenchmark> WORKLOADS =
      List.of(new PetclinicLoadBenchmark(), new WebFluxLoadBenchmark(), new ReactorLoadBenchmark());

  public static LoadBenchmark get(String id) {
    validateId(id);
    return WORKLOADS.stream()
        .filter(workload -> workload.id().equals(id))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Unknown load benchmark workload: " + id));
  }

  static void validateId(String id) {
    if (id == null || !id.matches("[a-z][a-z0-9-]*")) {
      throw new IllegalArgumentException("Invalid load benchmark workload: " + id);
    }
  }

  public static void main(String[] args) {
    if (args.length != 1) {
      throw new IllegalArgumentException("Expected one load benchmark workload ID");
    }
    get(args[0]);
  }

  private LoadBenchmarkRegistry() {}
}
