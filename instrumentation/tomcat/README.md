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
  running host, or started or stopped along with it, for versions `[7,)`. A reload of a web
  application is reported as an undeploy followed by a deploy. Limitation: Tomcat shutdown may
  prevent the undeploy/shutdown spans from being reported before the SDK shutdown.

## Settings for the `tomcat-lifecycle-7.0` instrumentation

| System property                                                      | Type    | Default | Description                                                                                                                                                                                                                                                                                        |
| -------------------------------------------------------------------- | ------- | ------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `otel.instrumentation.tomcat-lifecycle.enabled`                      | Boolean | `false` | Enables the instrumentation, which is disabled by default.                                                                                                                                                                                                                                         |
| `otel.instrumentation.tomcat-lifecycle.experimental-span-attributes` | Boolean | `false` | Enables the experimental `tomcat.context` attribute on `Tomcat deploy` and `Tomcat undeploy` spans. Its value is the context name with a leading `/` (`/` for the root application), as in the `tomcat.context` JMX metric attribute. Without it, these spans do not identify the web application. |

Instrumentations in `tomcat-7.0` and `tomcat-10.0` are mutually exclusive, this is guaranteed by
`tomcat-10.0` instrumentation checking that its `Request` class uses `jakarta.servlet` classes, and
the `tomcat-7.0` module doing the opposite check.
