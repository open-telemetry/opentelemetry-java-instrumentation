rootProject.name = "opentelemetry-agent-overhead-test"

if (providers.gradleProperty("loadBenchmarkAgentDir").isPresent &&
  providers.gradleProperty("loadBenchmarkWorkload").orNull == "webflux"
) {
  includeBuild("webflux")
}
