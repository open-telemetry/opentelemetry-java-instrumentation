plugins {
  id("otel.javaagent-instrumentation")
  id("otel.nullaway-conventions")
}

// This module is only used as a dependency for the ibmmq-9.0 and ibmmq-9.3 javaagent modules and
// does not contain any InstrumentationModule
