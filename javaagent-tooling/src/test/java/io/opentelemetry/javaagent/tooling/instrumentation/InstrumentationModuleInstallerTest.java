/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.tooling.instrumentation;

import static java.util.Collections.singletonList;
import static net.bytebuddy.matcher.ElementMatchers.none;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;
import static org.mockito.Mockito.mock;

import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.opentelemetry.javaagent.extension.instrumentation.internal.AgentDistributionConfig;
import io.opentelemetry.sdk.autoconfigure.spi.ConfigProperties;
import io.opentelemetry.sdk.autoconfigure.spi.internal.DefaultConfigProperties;
import java.lang.instrument.Instrumentation;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class InstrumentationModuleInstallerTest {

  @BeforeEach
  @AfterEach
  void resetDistributionConfig() {
    AgentDistributionConfig.resetForTest();
  }

  @ParameterizedTest
  @MethodSource("enablementCases")
  void installsOnlyEnabledModules(
      Boolean commonDefaultEnabled,
      Boolean moduleDefaultEnabled,
      Boolean primaryEnabled,
      Boolean aliasEnabled,
      boolean expectedEnabled) {
    Map<String, String> properties = new HashMap<>();
    if (commonDefaultEnabled != null) {
      properties.put(
          "otel.instrumentation.common.default-enabled", commonDefaultEnabled.toString());
    }
    if (primaryEnabled != null) {
      properties.put("otel.instrumentation.test-module-1.0.enabled", primaryEnabled.toString());
    }
    if (aliasEnabled != null) {
      properties.put("otel.instrumentation.test-module.enabled", aliasEnabled.toString());
    }
    ConfigProperties config = DefaultConfigProperties.createFromMap(properties);
    AgentDistributionConfig.set(AgentDistributionConfig.fromConfigProperties(config));

    AgentBuilder parentBuilder = new AgentBuilder.Default();
    InstrumentationModuleInstaller installer =
        new InstrumentationModuleInstaller(
            mock(Instrumentation.class), getClass().getClassLoader());
    AgentBuilder result =
        installer.install(new TestModule(moduleDefaultEnabled), parentBuilder, config);

    if (expectedEnabled) {
      assertThat(result).isNotSameAs(parentBuilder);
    } else {
      assertThat(result).isSameAs(parentBuilder);
    }
  }

  private static Stream<Arguments> enablementCases() {
    return Stream.of(
        argumentSet("enabled when no defaults are configured", null, null, null, null, true),
        argumentSet("inherits common disablement", false, null, null, null, false),
        argumentSet(
            "module default-on overrides common disablement", false, true, null, null, true),
        argumentSet(
            "module default-off overrides common enablement", true, false, null, null, false),
        argumentSet("primary enables a default-off module", true, false, true, null, true),
        argumentSet("alias disables a default-on module", false, true, null, false, false),
        argumentSet("alias enables when primary is unset", false, null, null, true, true),
        argumentSet("primary disablement wins over enabled alias", true, null, false, true, false),
        argumentSet("primary enablement wins over disabled alias", false, null, true, false, true));
  }

  private static final class TestModule extends InstrumentationModule {
    private final Boolean defaultEnabled;

    private TestModule(Boolean defaultEnabled) {
      super("test-module-1.0", "test-module");
      this.defaultEnabled = defaultEnabled;
    }

    @Override
    public boolean defaultEnabled() {
      return defaultEnabled != null ? defaultEnabled : super.defaultEnabled();
    }

    @Override
    public List<TypeInstrumentation> typeInstrumentations() {
      return singletonList(
          new TypeInstrumentation() {
            @Override
            public ElementMatcher<TypeDescription> typeMatcher() {
              return none();
            }

            @Override
            public void transform(TypeTransformer transformer) {}
          });
    }
  }
}
