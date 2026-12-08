# Settings for the Nacos client instrumentation

This instrumentation is disabled by default. Enable it with
`-Dotel.instrumentation.nacos-client.enabled=true`.

| System property                                                  | Type    | Default | Description                                         |
| ---------------------------------------------------------------- | ------- | ------- | --------------------------------------------------- |
| `otel.instrumentation.nacos-client.enabled`                      | Boolean | `false` | Enable the Nacos client instrumentation.            |
| `otel.instrumentation.nacos-client.experimental-span-attributes` | Boolean | `false` | Enable the capture of experimental span attributes. |
