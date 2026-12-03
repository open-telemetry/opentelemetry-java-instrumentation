import java.util.Properties

rootProject.name = "opentelemetry-agent-overhead-test"

val scenarioInput = providers.gradleProperty("loadBenchmarkScenario")
  .orElse(providers.gradleProperty("loadBenchmarkWorkload"))
require(!scenarioInput.isPresent || providers.gradleProperty("loadBenchmarkAgentDir").isPresent) {
  "Selecting a load benchmark scenario requires -PloadBenchmarkAgentDir"
}
if (providers.gradleProperty("loadBenchmarkAgentDir").isPresent) {
  val id = scenarioInput.getOrElse("petclinic")
  val identifier = Regex("[a-z][a-z0-9-]*")
  require(identifier.matches(id)) { "Invalid load benchmark scenario: $id" }
  val definition = settingsDir.resolve("scenarios/$id/scenario.properties")
  require(definition.isFile) { "Unknown load benchmark scenario: $id" }
  val app = definition.reader(Charsets.UTF_8).use { Properties().apply { load(it) } }.getProperty("app", "")
  require(identifier.matches(app)) { "Invalid app in $definition: $app" }
  val appDir = settingsDir.resolve("apps/$app")
  require(appDir.resolve("app.properties").isFile) { "Unknown load benchmark app: $app" }
  if (appDir.resolve("settings.gradle.kts").isFile) {
    includeBuild(appDir) { name = "load-benchmark-app" }
  }
}
