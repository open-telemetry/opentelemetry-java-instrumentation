import { runIteration } from "./fixed-rate.js";

export { options, handleSummary } from "./fixed-rate.js";

export default function () {
    runIteration("http://petclinic:9966/petclinic/api/owners/1");
}
