import type { PluginClass } from "@runelite/client/plugins/Plugin";
import { ObjectMarkerNamesPlugin } from "../tobmarkernames/ObjectMarkerNamesPlugin";
import { TobQolPlugin } from "../tobqol/TobQolPlugin";
import { NyloerPlugin } from "../tobnyloer/NyloerPlugin";
import { NyloDeathIndicatorsPlugin } from "../tobdeathindicators/NyloDeathIndicatorsPlugin";
import { PredictedHitsPlugin } from "../tobpredictedhits/PredictedHitsPlugin";
import { SpecialCounterPlugin } from "../tobspecialcounter/SpecialCounterPlugin";
import { PartyPlugin } from "../tobparty/PartyPlugin";
import { AntiDragPlugin } from "../tobantidrag/AntiDragPlugin";

/** The ToB practice plugins, registered after the TSPS core plugins they build on. */
export const TOB_PLUGINS: ReadonlyArray<PluginClass> = [
    ObjectMarkerNamesPlugin,
    TobQolPlugin,
    NyloerPlugin,
    NyloDeathIndicatorsPlugin,
    PredictedHitsPlugin,
    SpecialCounterPlugin,
    PartyPlugin,
    AntiDragPlugin,
];
