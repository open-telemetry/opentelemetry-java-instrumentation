export function isSeededOwner(response) {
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
}
