import { check } from "k6";
import exec from "k6/execution";
import { Gauge } from "k6/metrics";

const startTime = new Gauge("load_start_epoch_ms");

export const options = {
    maxRedirects: 0,
    scenarios: {
        load: {
            executor: "constant-arrival-rate",
            rate: Number(__ENV.BENCHMARK_RATE),
            timeUnit: "1s",
            duration: `${__ENV.BENCHMARK_SECONDS}s`,
            preAllocatedVUs: 128,
            gracefulStop: "10s",
        },
    },
};

export function runIteration(checkResponse) {
    if (exec.scenario.iterationInTest === 0) {
        startTime.add(exec.scenario.startTime);
    }
    check(checkResponse(), { "correct response": (valid) => valid });
}

export function handleSummary(data) {
    return { [__ENV.BENCHMARK_SUMMARY]: JSON.stringify(data, null, 2) };
}
