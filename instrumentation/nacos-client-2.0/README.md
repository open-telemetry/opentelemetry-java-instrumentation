# Settings for the Nacos client instrumentation

This instrumentation is disabled by default. Enable it with
`-Dotel.instrumentation.nacos-client.enabled=true`.

| System property                                                  | Type    | Default | Description                                         |
| ---------------------------------------------------------------- | ------- | ------- | --------------------------------------------------- |
| `otel.instrumentation.nacos-client.enabled`                      | Boolean | `false` | Enable the Nacos client instrumentation.            |
| `otel.instrumentation.nacos-client.experimental-span-attributes` | Boolean | `false` | Enable the capture of experimental span attributes. |

## Context propagation

The instrumentation injects the context into the headers of the requests the client sends, and
extracts it from the headers of the requests the server pushes to the client. A trace continues
across the Nacos server only when the server propagates these headers as well.
