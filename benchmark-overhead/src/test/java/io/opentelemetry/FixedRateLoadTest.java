/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FixedRateLoadTest {
  @TempDir Path tempDir;

  @Test
  void readsK6MeasurementsWhenNoDroppedIterationMetricWasEmitted() {
    assertThat(
            FixedRateLoad.read(
                """
                {"metrics":{
                  "load_start_epoch_ms":{"values":{"value":1800000000000}},
                  "http_reqs":{"values":{"count":72000}},
                  "iterations":{"values":{"count":71999}},
                  "checks":{"values":{"passes":71998,"fails":1}},
                  "http_req_duration":{"values":{"p(95)":1.25}}
                }}
                """))
        .isEqualTo(new FixedRateLoad.Phase(1800000000000L, 72000, 71999, 71999, 1, 0, 1.25));
  }

  @Test
  void writesMeasuredNumbersEvenWhenTheTargetIsNotMet() throws Exception {
    Path output = tempDir.resolve("summary.md");
    var warmup = new FixedRateLoad.Phase(0, 36000, 36000, 36000, 0, 0, 2.5);
    var clean = new FixedRateLoad.Phase(0, 72000, 72000, 72000, 0, 0, 2.5);
    var overloaded = new FixedRateLoad.Phase(0, 71997, 71997, 71997, 1, 3, 5.5);
    assertThatThrownBy(() ->
            FixedRateLoad.writeReport(
                output,
                "Petclinic",
                List.of(
                    new FixedRateLoad.Measurement("none", warmup, clean, 1.125),
                    new FixedRateLoad.Measurement("latest", warmup, overloaded, 1.5))))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("latest measurement: 71,997 requests (target 72,000)");
    assertThat(Files.readString(output))
        .contains("| none | 600 | 72,000 | 0 | 0 | 2.500 | 1.125 |")
        .contains("| latest | 600 | 71,997 | 1 | 3 | 5.500 | 1.500 |");
  }

  @Test
  void usesOnlyProcessCpuBetweenTheK6WindowBoundaries() {
    var samples =
        List.of(
            new ProcessCpu.Sample(1000, 10),
            new ProcessCpu.Sample(2000, 11),
            new ProcessCpu.Sample(3000, 15),
            new ProcessCpu.Sample(4000, 17));
    assertThat(ProcessCpu.averageCores(samples, 1500, 3500)).isEqualTo(2.75);
    assertThatThrownBy(() -> ProcessCpu.averageCores(samples, 1500, 4001))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("No CPU samples bracket k6 timestamp 4001");
    assertThat(ProcessCpu.cpuTicks("1234 (name with ) spaces) R 1 2 3 4 5 6 7 8 9 10 92 19 13"))
        .isEqualTo(111);
  }
}
