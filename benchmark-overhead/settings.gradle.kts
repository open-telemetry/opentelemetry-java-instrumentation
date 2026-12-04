rootProject.name = "opentelemetry-agent-overhead-test"

val workloadInput = providers.gradleProperty("loadBenchmarkScenario")
require(!workloadInput.isPresent || providers.gradleProperty("loadBenchmarkAgentDir").isPresent) {
  "Selecting a load benchmark scenario requires -PloadBenchmarkAgentDir=<dir>"
}
if (providers.gradleProperty("loadBenchmarkAgentDir").isPresent) {
  require(workloadInput.isPresent) {
    "A load benchmark agent directory requires -PloadBenchmarkScenario=<id>"
  }
  val id = workloadInput.get()
  val identifier = Regex("[a-z][a-z0-9-]*")
  require(identifier.matches(id)) { "Invalid load benchmark workload: $id" }
  val script = settingsDir.resolve("load-benchmarks/$id/load.js")
  require(script.isFile) { "Unknown load benchmark workload: $id" }
  val appDir = settingsDir.resolve("apps/$id")
  if (appDir.resolve("settings.gradle.kts").isFile) {
    includeBuild(appDir) { name = "load-benchmark-app" }
  }
}
