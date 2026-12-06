/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.logback.mdc.v1_0.internal;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.util.Collections.singletonMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MdcContextTest {
  @Test
  void retainsOriginalValuesAcrossEnrichment() {
    Map<String, String> applicationMdc = singletonMap("key", "application");
    MdcContext enriched = new MdcContext(applicationMdc);
    enriched.putEnrichment("key", "enriched");
    enriched.putEnrichment("other", "value");
    MdcContext nested = new MdcContext(enriched);
    nested.putEnrichment("key", "nested");

    assertThat(nested).containsOnly(entry("key", "nested"), entry("other", "value"));
    assertThat(MdcContext.getApplicationMdc(nested)).containsOnly(entry("key", "application"));
    assertThat(MdcContext.getApplicationMdc(enriched)).containsOnly(entry("key", "application"));
    assertThat(MdcContext.getApplicationMdc(applicationMdc)).isSameAs(applicationMdc);
  }

  @Test
  void handlesAbsentApplicationMdc() {
    MdcContext enriched = new MdcContext(null);
    enriched.putEnrichment("key", "enriched");

    assertThat(enriched).containsOnly(entry("key", "enriched"));
    assertThat(MdcContext.getApplicationMdc(enriched)).isEmpty();
  }

  @Test
  void serializesAsPlainMap() throws Exception {
    MdcContext enriched = new MdcContext(singletonMap("key", "application"));
    enriched.putEnrichment("key", "enriched");
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
      output.writeObject(enriched);
    }

    assertThat(new String(bytes.toByteArray(), ISO_8859_1)).doesNotContain("application");
    try (ObjectInputStream input =
        new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
      assertThat(input.readObject())
          .isExactlyInstanceOf(HashMap.class)
          .isEqualTo(singletonMap("key", "enriched"));
    }
  }

  @Test
  void tracksMapAndViewMutations() {
    Map<String, String> original = new HashMap<>();
    original.put("collision", "original");
    original.put("remove", "secret");
    MdcContext mdc = new MdcContext(original);
    mdc.putEnrichment("collision", "synthetic");
    mdc.putEnrichment("synthetic", "trace");
    mdc.put("addition", "added");
    mdc.compute("collision", (key, value) -> value);
    mdc.entrySet().removeIf(entry -> entry.getKey().equals("remove"));
    mdc.entrySet().stream()
        .filter(entry -> entry.getKey().equals("synthetic"))
        .findFirst()
        .get()
        .setValue("replacement");

    assertThat(MdcContext.getApplicationMdc(mdc))
        .containsOnly(
            entry("collision", "synthetic"),
            entry("addition", "added"),
            entry("synthetic", "replacement"));
    assertThat(original).containsOnly(entry("collision", "original"), entry("remove", "secret"));
    mdc.values().remove("replacement");
    mdc.keySet().remove("collision");
    assertThat(MdcContext.getApplicationMdc(mdc)).containsOnly(entry("addition", "added"));
    mdc.clear();
    assertThat(mdc).isEmpty();
    assertThat(MdcContext.getApplicationMdc(mdc)).isEmpty();
  }
}
