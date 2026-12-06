import { check } from "k6";
import exec from "k6/execution";
import { Counter, Gauge, Trend } from "k6/metrics";

const startTime = new Gauge("load_start_epoch_ms");
const windowCompleted = new Counter("window_completed");
const windowRequestDuration = new Trend("window_request_duration", true);

export const options = {
    maxRedirects: 0,
    summaryTrendStats: ["avg", "min", "med", "max", "p(90)", "p(95)", "p(99)"],
    scenarios: {
        load: {
            executor: "constant-arrival-rate",
            rate: Number(__ENV.BENCHMARK_RATE),
            timeUnit: "1s",
            duration: `${__ENV.BENCHMARK_SECONDS}s`,
            // Leave room for a cold JVM to take over a second to serve its first requests.
            preAllocatedVUs: 1024,
            gracefulStop: "10s",
        },
    },
};

export function runIteration(request, isValid) {
    if (exec.scenario.iterationInTest === 0) {
        startTime.add(exec.scenario.startTime);
    }
    const scenarioStart = exec.scenario.startTime;
    const scenarioEnd = scenarioStart + Number(__ENV.BENCHMARK_SECONDS) * 1000;
    const response = request();
    recordWindowCompletion(
        scenarioStart,
        scenarioEnd,
        Date.now(),
        response.timings.duration,
    );
    check(response, { "valid response": isValid });
}

export function recordWindowCompletion(startMillis, endMillis, completedAtMillis, durationMillis) {
    if (completedAtMillis < startMillis || completedAtMillis >= endMillis) {
        return false;
    }
    windowCompleted.add(1);
    windowRequestDuration.add(durationMillis);
    return true;
}

export function handleSummary(data) {
    return { [__ENV.BENCHMARK_SUMMARY]: JSON.stringify(data, null, 2) };
}
