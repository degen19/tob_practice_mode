import type { PluginClass } from "@runelite/client/plugins/Plugin";
import { ObjectMarkerNamesPlugin } from "../tobmarkernames/ObjectMarkerNamesPlugin";
import { TobQolPlugin } from "../tobqol/TobQolPlugin";

/** The ToB practice plugins, registered after the TSPS core plugins they build on. */
export const TOB_PLUGINS: ReadonlyArray<PluginClass> = [
    ObjectMarkerNamesPlugin,
    TobQolPlugin,
];
