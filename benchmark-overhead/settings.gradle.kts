rootProject.name = "opentelemetry-agent-overhead-test"

val workloadInput = gradle.startParameter.projectProperties["loadBenchmarkScenario"]
val agentDir = gradle.startParameter.projectProperties["loadBenchmarkAgentDir"]
require(workloadInput == null || agentDir != null) {
  "Selecting a load benchmark scenario requires -PloadBenchmarkAgentDir=<dir>"
}
if (agentDir != null) {
  require(workloadInput != null) {
    "A load benchmark agent directory requires -PloadBenchmarkScenario=<id>"
  }
  val id = workloadInput
  val identifier = Regex("[a-z][a-z0-9-]*")
  require(identifier.matches(id)) { "Invalid load benchmark workload: $id" }
  val appDir = settingsDir.resolve("apps/$id")
  if (appDir.resolve("settings.gradle.kts").isFile) {
    includeBuild(appDir) { name = "load-benchmark-app" }
  }
}
