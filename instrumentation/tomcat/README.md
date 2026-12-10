# Instrumentation for Tomcat request handlers

Tomcat support is divided into the following sub-modules:

- `tomcat-common-7.0:javaagent` contains common type instrumentation, advice helper classes and abstract
  tracer used by the `javaagent` modules of all supported Tomcat versions
- `tomcat-7.0:javaagent` applies Tomcat request handler instrumentation for versions `[7, 10)`
- `tomcat-10.0:javaagent` applies Tomcat request handler instrumentation for versions `[10,)`
- `tomcat-lifecycle-7.0:javaagent` is disabled by default, set
  `otel.instrumentation.tomcat-lifecycle.enabled=true` to enable it. It emits internal
  `Tomcat startup` and `Tomcat shutdown` spans around `Server.start()` and `Server.stop()`, and
  `Tomcat deploy` and `Tomcat undeploy` spans when a web application is added to or removed from a
  running host, for versions `[7,)`. It is independent of the servlet API, so a single module covers
  `javax` and `jakarta` Tomcat versions. This instrumentation is experimental: the span names and
  attributes (for example `tomcat.context`) are not defined by semantic conventions and may change

Instrumentations in `tomcat-7.0` and `tomcat-10.0` are mutually exclusive, this is guaranteed by
`tomcat-10.0` instrumentation checking that its `Request` class uses `jakarta.servlet` classes, and
the `tomcat-7.0` module doing the opposite check.
