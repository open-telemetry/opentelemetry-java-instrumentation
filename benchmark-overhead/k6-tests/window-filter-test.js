import { check } from "k6";
import { recordWindowCompletion } from "../k6/fixed-rate.js";

export const options = {
    vus: 1,
    iterations: 1,
    thresholds: { checks: ["rate==1"] },
};

export default function () {
    const start = 1000;
    const end = 2000;
    const beforeStart = recordWindowCompletion(start, end, 999, 100);
    const atStart = recordWindowCompletion(start, end, 1000, 10);
    const beforeEnd = recordWindowCompletion(start, end, 1999, 20);
    const atEnd = recordWindowCompletion(start, end, 2000, 100);
    const afterEnd = recordWindowCompletion(start, end, 2001, 100);
    check(
        { beforeStart, atStart, beforeEnd, atEnd, afterEnd },
        { "records only completions in the half-open window": (result) =>
            !result.beforeStart && result.atStart && result.beforeEnd && !result.atEnd && !result.afterEnd },
    );
}

export function handleSummary(data) {
    return { [__ENV.K6_TEST_SUMMARY]: JSON.stringify(data, null, 2) };
}
