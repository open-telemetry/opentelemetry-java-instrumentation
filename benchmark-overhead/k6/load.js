import http from "k6/http";
import { check } from "k6";
import { runIteration, options as fixedRateOptions, handleSummary as fixedRateSummary } from "./fixed-rate.js";
import { isSeededOwner } from "../load-benchmarks/seeded-owner.js";

const preflight = __ENV.BENCHMARK_PREFLIGHT === "true";

export const options = preflight
    ? { maxRedirects: 0, vus: 1, iterations: 1 }
    : fixedRateOptions;

export function handleSummary(data) {
    return preflight
        ? { stdout: `Preflight checks: ${JSON.stringify(data.metrics.checks || {})}\n` }
        : fixedRateSummary(data);
}

export default function () {
    const request = () => http.get(__ENV.BENCHMARK_URL, { timeout: "5s" });
    if (preflight) {
        check(request(), { "valid response": isSeededOwner });
    } else {
        runIteration(request, isSeededOwner);
    }
}
