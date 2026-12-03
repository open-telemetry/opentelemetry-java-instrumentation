import exec from "k6/execution";
import http from "k6/http";
import { runIteration } from "../../k6/fixed-rate.js";
import { readBody, validOwnerResponse } from "./validation.js";

export { options, handleSummary } from "../../k6/fixed-rate.js";

export default function () {
    const requestId = `request-${exec.scenario.iterationInTest}`;
    runIteration(
        () => http.get(`${__ENV.BENCHMARK_BASE_URL}/reactor/owner`, {
            headers: { "X-Request-Id": requestId },
            timeout: "5s",
        }),
        (response) => validOwnerResponse(response.status, readBody(response), requestId, __ENV.EXPECT_AUTOMATIC),
    );
}
