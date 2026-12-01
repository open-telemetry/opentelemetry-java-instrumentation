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

- A starter test module using a separate `testDeclarativeConfig` source set sets
- A starter test module that covers both modes keeps declarative tests in a separate
  `testDeclarativeConfig` source set whose `resources/application.yaml` sets `otel.file_format`.
  Mode selection follows `EarlyConfig.isDeclarativeConfig`, not an in-test flag.

- Cover mode-specific wiring in the normal and declarative source sets when the mode is fixed
  for a shared context or JVM, as in `@SpringBootTest` applications. `ApplicationContextRunner`
  and `SpringApplication` tests that set `otel.file_format` per context can cover both modes in
  one class. Neither requires duplicate behavior matrices for equivalent flat/YAML settings.
