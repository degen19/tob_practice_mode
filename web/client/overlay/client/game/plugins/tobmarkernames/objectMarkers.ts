import type { LocType } from "../../../rs/config/loctype/LocType";
import type { SceneLoc } from "../../scene/SceneGeometry";

/** What this plugin reads of the hub's Object Markers (object-indicators), which loads from its own package. */
export const OBJECT_MARKERS_KEY = "objectindicatorsplugin";
export const UNMARK = "Unmark object";

export type ObjectPoint = { id: number; name: string; regionId: number; regionX: number; regionY: number; z: number };
export type MarkedObject = { loc: SceneLoc; point: ObjectPoint };

export interface ObjectMarkers {
    readonly objects: readonly MarkedObject[];
    isStarted(): boolean;
    isLoggedIn(): boolean;
    playerPlane(): number;
    locType(id: number): LocType | undefined;
    shouldDraw(object: MarkedObject): boolean;
    borderColor(object: MarkedObject): number;
}
