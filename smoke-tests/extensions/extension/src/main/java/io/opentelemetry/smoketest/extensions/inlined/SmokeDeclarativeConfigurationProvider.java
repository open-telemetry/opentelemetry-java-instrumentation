/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.smoketest.extensions.inlined;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.google.auto.service.AutoService;
import io.opentelemetry.sdk.autoconfigure.declarativeconfig.DeclarativeConfiguration;
import io.opentelemetry.sdk.autoconfigure.declarativeconfig.DeclarativeConfigurationProvider;
import io.opentelemetry.sdk.autoconfigure.declarativeconfig.model.OpenTelemetryConfigurationModel;
import java.io.ByteArrayInputStream;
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
    if (Boolean.getBoolean("otel.smoketest.declarative")) {
      String yaml =
          "file_format: '1.1'\n"
              + "distribution:\n"
              + "  javaagent:\n"
              + "    instrumentation:\n"
              + "      default_enabled: false\n"
              + "      enabled: [smoke_test_extension_inlined]\n";
      model = DeclarativeConfiguration.parse(new ByteArrayInputStream(yaml.getBytes(UTF_8)));
    } else {
      model = null;
    }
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
