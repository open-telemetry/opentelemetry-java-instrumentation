/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.smoketest.extensions.inlined;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Collections.singletonList;
import static java.util.Collections.singletonMap;

import com.google.auto.service.AutoService;
import io.opentelemetry.sdk.autoconfigure.declarativeconfig.DeclarativeConfiguration;
import io.opentelemetry.sdk.autoconfigure.declarativeconfig.DeclarativeConfigurationProvider;
import io.opentelemetry.sdk.autoconfigure.declarativeconfig.model.DistributionModel;
import io.opentelemetry.sdk.autoconfigure.declarativeconfig.model.OpenTelemetryConfigurationModel;
import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;

@AutoService(DeclarativeConfigurationProvider.class)
public class SmokeDeclarativeConfigurationProvider implements DeclarativeConfigurationProvider {
  private static final AtomicBoolean constructed = new AtomicBoolean();
  @Nullable private final OpenTelemetryConfigurationModel model;
  private boolean called;

  public SmokeDeclarativeConfigurationProvider() {
    if (constructed.getAndSet(true)) {
      throw new IllegalStateException("Configuration provider constructed twice");
    }
    String mode = System.getProperty("otel.smoketest.declarative", "");
    if (mode.equals("yaml")) {
      String yaml =
          "file_format: '1.1'\n"
              + "distribution:\n"
              + "  javaagent:\n"
              + "    instrumentation:\n"
              + "      default_enabled: false\n"
              + "      enabled: [smoke_test_extension_inlined]\n";
      model = DeclarativeConfiguration.parse(new ByteArrayInputStream(yaml.getBytes(UTF_8)));
    } else if (mode.equals("model")) {
      model =
          new OpenTelemetryConfigurationModel()
              .setFileFormat("1.1")
              .setDistribution(
                  new DistributionModel()
                      .setExtensionProperty(
                          "javaagent",
                          singletonMap("instrumentation", javaagentInstrumentation())));
    } else {
      model = null;
    }
  }

  private static Map<String, Object> javaagentInstrumentation() {
    Map<String, Object> instrumentation = new HashMap<>();
    instrumentation.put("default_enabled", false);
    instrumentation.put("enabled", singletonList("smoke_test_extension_inlined"));
    return instrumentation;
  }

  @Override
  @Nullable
  public OpenTelemetryConfigurationModel getConfigurationModel() {
    if (called) {
      throw new IllegalStateException("Configuration provider called twice");
    }
    called = true;
    return model;
  }
}
