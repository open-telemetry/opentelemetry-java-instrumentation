# Settings for the Spring AI instrumentation

| System property                                      | Type    | Default | Description                                                                                                                                                 |
| ---------------------------------------------------- | ------- | ------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `otel.instrumentation.genai.capture-message-content` | Boolean | `false` | Record content of system, user, assistant, and tool messages in log events, and tool arguments/results on `execute_tool` spans. May contain sensitive data. |

This instrumentation creates GenAI spans and metrics for `ChatModel.call`, `ChatModel.stream`, and `ToolCallback.call`.
It is provider-neutral and supports Spring AI 1.x and 2.x model implementations.
