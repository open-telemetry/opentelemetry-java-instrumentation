import http from "k6/http";
import { runIteration } from "./fixed-rate.js";
import { isSeededOwner } from "../load-benchmarks/seeded-owner.js";

export { options, handleSummary } from "./fixed-rate.js";

export default function () {
    runIteration(
        () => http.get(`${__ENV.BENCHMARK_BASE_URL}/petclinic/api/owners/1`, { timeout: "5s" }),
        isSeededOwner,
    );
}
