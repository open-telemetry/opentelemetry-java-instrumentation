import http from "k6/http";
import { runIteration } from "./fixed-rate.js";

export { options, handleSummary } from "./fixed-rate.js";

export default function () {
    runIteration(() => {
        const response = http.get("http://petclinic:9966/petclinic/api/owners/1", {
            timeout: "5s",
        });
        if (response.status !== 200) {
            return false;
        }
        let owner;
        try {
            owner = response.json();
        } catch {
            return false;
        }
        return owner?.id === 1
            && owner.firstName === "George"
            && owner.lastName === "Franklin"
            && owner.address === "110 W. Liberty St."
            && owner.city === "Madison"
            && owner.telephone === "6085551023";
    });
}
