import { check } from "k6";
import http from "k6/http";
import { readBody, validAgentHook, validOwnerResponse } from "./validation.js";

export default function () {
    const requestId = `preflight-${__ENV.BENCHMARK_VARIANT}`;
    const response = http.get(`${__ENV.BENCHMARK_BASE_URL}/reactor/probe`, {
        headers: { "X-Request-Id": requestId },
        redirects: 0,
        timeout: "5s",
    });
    const body = readBody(response);
    check(body, {
        "seeded owner and request context": (body) =>
            validOwnerResponse(response.status, body, requestId, __ENV.EXPECT_AUTOMATIC),
        "agent Reactor hook": (body) => validAgentHook(body, __ENV.EXPECT_AGENT_HOOK),
    });
    console.log(`Reactor preflight HTTP ${response.status}: ${response.body}`);
}
