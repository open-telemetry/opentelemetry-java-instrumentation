/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.UncheckedIOException;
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
    Path stat = Path.of("/proc", Long.toString(pid), "stat");
    long ticksPerSecond = clockTicksPerSecond();
    List<Sample> samples = new ArrayList<>();
    samples.add(readSample(stat, ticksPerSecond));
    ScheduledFuture<?> sampling;
    try (var executor = Executors.newSingleThreadScheduledExecutor()) {
      sampling =
          executor.scheduleWithFixedDelay(
              () -> {
                try {
                  samples.add(readSample(stat, ticksPerSecond));
                } catch (IOException e) {
                  throw new UncheckedIOException("Could not read " + stat, e);
                }
              },
              1,
              1,
              TimeUnit.SECONDS);
      try {
        workload.run();
      } finally {
        sampling.cancel(false);
      }
    }
    if (!sampling.isCancelled()) {
      sampling.get();
    }
    samples.add(readSample(stat, ticksPerSecond));
    List<String> rows = new ArrayList<>();
    rows.add("epoch_ms,process_cpu_seconds");
    for (Sample sample : samples) {
      rows.add(sample.epochMillis() + "," + sample.cpuSeconds());
    }
    Files.write(output, rows);
    return samples;
  }

  private static Sample readSample(Path stat, long ticksPerSecond) throws IOException {
    long before = System.currentTimeMillis();
    long ticks = cpuTicks(Files.readString(stat));
    long after = System.currentTimeMillis();
    return new Sample(before + (after - before) / 2, (double) ticks / ticksPerSecond);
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

  static long cpuTicks(String stat) {
    // comm can contain spaces and parentheses; utime and stime are fields 14 and 15.
    String[] fields = stat.substring(stat.lastIndexOf(')') + 2).split(" ");
    return Long.parseLong(fields[11]) + Long.parseLong(fields[12]);
  }

  private static long clockTicksPerSecond() throws IOException, InterruptedException {
    Process process = new ProcessBuilder("getconf", "CLK_TCK").redirectErrorStream(true).start();
    String output = new String(process.getInputStream().readAllBytes(), UTF_8).trim();
    if (process.waitFor() != 0) {
      throw new IllegalStateException("getconf CLK_TCK failed: " + output);
    }
    return Long.parseLong(output);
  }

  private ProcessCpu() {}
}
