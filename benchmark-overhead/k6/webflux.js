import { runIteration } from "./fixed-rate.js";

export { options, handleSummary } from "./fixed-rate.js";

export default function () {
    runIteration("http://webflux:8080/owners/1");
}
