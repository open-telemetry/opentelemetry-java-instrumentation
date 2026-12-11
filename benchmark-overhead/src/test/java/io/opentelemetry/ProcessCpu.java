/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

final class ProcessCpu {
  record Sample(long epochMillis, double cpuSeconds) {}

  static List<Sample> sampleDuring(long pid, Path output, Runnable workload) throws Exception {
    ProcessHandle process =
        ProcessHandle.of(pid)
            .orElseThrow(() -> new IllegalStateException("Process not found: " + pid));
    List<Sample> samples = new ArrayList<>();
    samples.add(readSample(process));
    ScheduledFuture<?> sampling;
    try (var executor = Executors.newSingleThreadScheduledExecutor()) {
      sampling =
          executor.scheduleWithFixedDelay(
              () -> samples.add(readSample(process)), 1, 1, TimeUnit.SECONDS);
      try {
        workload.run();
      } finally {
        sampling.cancel(false);
      }
    }
    if (!sampling.isCancelled()) {
      sampling.get();
    }
    samples.add(readSample(process));
    List<String> rows = new ArrayList<>();
    rows.add("epoch_ms,process_cpu_seconds");
    for (Sample sample : samples) {
      rows.add(sample.epochMillis() + "," + sample.cpuSeconds());
    }
    Files.write(output, rows);
    return samples;
  }

  private static Sample readSample(ProcessHandle process) {
    long before = System.currentTimeMillis();
    double cpuSeconds =
        process
                .info()
                .totalCpuDuration()
                .orElseThrow(() ->
                    new IllegalStateException("CPU time unavailable for process " + process.pid()))
                .toNanos()
            / 1e9;
    long after = System.currentTimeMillis();
    return new Sample(before + (after - before) / 2, cpuSeconds);
  }

  static double averageCores(List<Sample> samples, long startMillis, long endMillis) {
    double cpuSeconds = interpolate(samples, endMillis) - interpolate(samples, startMillis);
    if (cpuSeconds <= 0) {
      throw new IllegalStateException("JVM CPU time did not advance");
    }
    return cpuSeconds * 1000 / (endMillis - startMillis);
  }

  private static double interpolate(List<Sample> samples, long epochMillis) {
    for (int i = 1; i < samples.size(); i++) {
      Sample before = samples.get(i - 1);
      Sample after = samples.get(i);
      if (before.epochMillis() <= epochMillis
          && epochMillis <= after.epochMillis()
          && before.epochMillis() < after.epochMillis()) {
        double fraction =
            (double) (epochMillis - before.epochMillis())
                / (after.epochMillis() - before.epochMillis());
        return before.cpuSeconds() + fraction * (after.cpuSeconds() - before.cpuSeconds());
      }
    }
    throw new IllegalStateException("No CPU samples bracket k6 timestamp " + epochMillis);
  }

  private ProcessCpu() {}
}
