rootProject.name = "opentelemetry-agent-overhead-test"

val workloadInput = providers.gradleProperty("loadBenchmarkScenario")
  .orElse(providers.gradleProperty("loadBenchmarkWorkload"))
require(!workloadInput.isPresent || providers.gradleProperty("loadBenchmarkAgentDir").isPresent) {
  "Selecting a load benchmark workload requires -PloadBenchmarkAgentDir"
}
if (providers.gradleProperty("loadBenchmarkAgentDir").isPresent) {
  val id = workloadInput.getOrElse("petclinic")
  val identifier = Regex("[a-z][a-z0-9-]*")
  require(identifier.matches(id)) { "Invalid load benchmark workload: $id" }
  val script = settingsDir.resolve("load-benchmarks/$id/load.js")
  require(script.isFile) { "Unknown load benchmark workload: $id" }
  val appDir = settingsDir.resolve("apps/$id")
  if (appDir.resolve("settings.gradle.kts").isFile) {
    includeBuild(appDir) { name = "load-benchmark-app" }
  }
}
