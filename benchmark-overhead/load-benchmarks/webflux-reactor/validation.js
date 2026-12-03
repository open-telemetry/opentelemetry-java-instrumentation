import { isSeededOwner } from "../seeded-owner.js";

export function readBody(response) {
    try {
        return response.json();
    } catch {
        return null;
    }
}

export function validOwnerResponse(status, body, requestId, automatic) {
    return isSeededOwner({ status, json: () => body?.owner })
        && body.requestId === requestId
        && (automatic === "true" && body.threadLocal === requestId
            || automatic === "false" && body.threadLocal === null);
}

export function validAgentHook(body, expectedHook) {
    return typeof body?.agentHook === "boolean" && String(body.agentHook) === expectedHook;
}
