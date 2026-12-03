import exec from "k6/execution";
import { readBody, validAgentHook, validOwnerResponse } from "./validation.js";

export const options = { vus: 1, iterations: 1 };

export default function () {
    const owner = {
        id: 1, firstName: "George", lastName: "Franklin",
        address: "110 W. Liberty St.", city: "Madison", telephone: "6085551023",
    };
    const restored = { owner, requestId: "one", threadLocal: "one" };
    const absent = { ...restored, threadLocal: null };
    const malformed = readBody({ json: () => JSON.parse("invalid") });

    if (!validOwnerResponse(200, restored, "one", "true")
        || !validOwnerResponse(200, absent, "one", "false")
        || validOwnerResponse(500, restored, "one", "true")
        || validOwnerResponse(200, malformed, "one", "true")
        || validOwnerResponse(200, { ...restored, requestId: "two" }, "one", "true")
        || validOwnerResponse(200, { ...restored, threadLocal: "two" }, "one", "true")
        || validOwnerResponse(200, absent, "one", "true")
        || validOwnerResponse(200, restored, "one", "false")
        || validOwnerResponse(200, absent, "one", undefined)
        || validOwnerResponse(200, { ...absent, owner: { ...owner, city: "wrong" } }, "one", "false")) {
        exec.test.abort("Reactor response validation did not enforce request isolation and owner data");
    }

    if (!validAgentHook({ agentHook: true }, "true")
        || !validAgentHook({ agentHook: false }, "false")
        || validAgentHook({ agentHook: true }, "false")
        || validAgentHook({ agentHook: "true" }, "true")
        || validAgentHook({}, "false")) {
        exec.test.abort("Reactor probe validation did not enforce the expected agent hook");
    }
}
