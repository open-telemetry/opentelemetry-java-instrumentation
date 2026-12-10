---
applyTo: "instrumentation/spring/**/*,smoke-tests-otel-starter/**/*,smoke-tests/images/spring-boot/**/*,smoke-tests/src/test/**/*"
---

# Spring Boot starter testing

Apply these rules to coverage for the library-mode `opentelemetry-spring-boot-starter`
and `OpenTelemetryAutoConfiguration`.

## Test layers

- `instrumentation/spring/spring-boot-autoconfigure/src/test` contains
  `ApplicationContextRunner` tests for bean wiring and conditionals without a real server.
- `smoke-tests-otel-starter/spring-boot-*` contains full-stack starter tests with real
  `@SpringBootTest` applications, random ports, HTTP calls, and in-memory OTLP assertions.
  Shared logic lives in `spring-boot-common` and `spring-smoke-testing`; version-specific
  and reactive modules exercise their corresponding runtimes.
- `smoke-tests/images/spring-boot` is a javaagent application image used by
  `smoke-tests/src/test`. It does not exercise the starter or put
  `OpenTelemetryAutoConfiguration` on its classpath.
- Use the starter smoke tests when coverage must establish that wiring produces working telemetry,
  not merely that a bean exists. Smoke coverage of a default-off capture setting should check
  that the field is absent by default and present when enabled. Verify exact formatting and
  sanitization in instrumentation tests unless starter wiring can change those values.

## Declarative mode

- In smoke projects exercising flat and declarative configuration in the same suite, run both in
  the default `test` source set so Spring can discover both contexts during native test AOT
  processing. Use `@ActiveProfiles("declarative")` to load `application-declarative.yaml`. Set
  `spring.config.activate.on-profile: "!declarative"` on the shared flat YAML document to exclude
  it from the declarative context. Use a separate fixture for startup cases that need different
  configuration.
- Outside profile-based smoke tests, keep declarative tests in `testDeclarativeConfig` with
  their own `resources/application.yaml` when the mode is fixed for a shared context or JVM.
  `ApplicationContextRunner` and `SpringApplication` tests that set `otel.file_format` per
  context can cover both modes in one class.
- Set `otel.file_format` before startup so `EarlyConfig.isDeclarativeConfig` selects the mode.
  Assert that the declarative configuration took effect, for example by checking a service name
  set in YAML. Equivalent flat and declarative settings do not need duplicate behavior matrices.
