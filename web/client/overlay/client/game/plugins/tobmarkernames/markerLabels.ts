export type MarkerLabel = { id: number; regionX: number; regionY: number; z: number; label: string };

export const LABEL_KEY_PREFIX = "region_";

export function parseLabels(json: string | null | undefined): MarkerLabel[] {
    if (!json) return [];
    try {
        const parsed = JSON.parse(json);
        if (!Array.isArray(parsed)) return [];
        return parsed.filter((e): e is MarkerLabel =>
            e && Number.isInteger(e.id) && Number.isInteger(e.regionX) && Number.isInteger(e.regionY)
            && Number.isInteger(e.z) && typeof e.label === "string" && e.label !== "");
    } catch {
        return [];
    }
}

export function serializeLabels(labels: readonly MarkerLabel[]): string {
    return JSON.stringify(labels.map(({ id, regionX, regionY, z, label }) => ({ id, regionX, regionY, z, label })));
}

export function sameMarker(a: Omit<MarkerLabel, "label">, b: Omit<MarkerLabel, "label">): boolean {
    return a.id === b.id && a.regionX === b.regionX && a.regionY === b.regionY && a.z === b.z;
}
