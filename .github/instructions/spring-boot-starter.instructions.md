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
  not merely that a bean exists.

## Declarative mode

- Test declarative startup wiring with `testDeclarativeConfig`'s `resources/application.yaml`
  setting `otel.file_format`. Keep that fixture off the flat startup classpath and load it
  before evaluating conditions; `ApplicationContextRunner` does not load it automatically.

- Tests that check settings or auto-configuration discovery without exercising configuration
  loading can set `otel.file_format` per context or test environment. Do not duplicate behavior
  matrices for equivalent flat/YAML settings.
