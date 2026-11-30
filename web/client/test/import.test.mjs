import { parseProperties, importProfile, runeliteColor } from "../src/plugins/import.js";
import assert from "node:assert";
const text = `#RuneLite profile
runelite.tileindicatorsplugin=true
tileindicators.highlightDestinationColor=-8355712
tileindicators.highlightCurrentTile=true
tileindicators.currentTileBorderWidth=1.5
groundMarker.region_12613=[{"regionId"\\:12613,"regionX"\\:32,"regionY"\\:14,"z"\\:0,"color"\\:"\\#FFFF00FF"}]
groundMarker.markerColor=\\#80FF0000
npcindicators.npcToHighlight=Nylocas Hagios, \\
    Nylocas Toxobolos
zoom.outerLimit=9999
runelite.cameraplugin=false
`;
const props = parseProperties(text);
assert.equal(props.get("npcindicators.npcToHighlight"), "Nylocas Hagios, Nylocas Toxobolos");
assert.equal(runeliteColor("-8355712"), "FF808080");
assert.equal(runeliteColor("#00ff00"), "FF00FF00");
const r = importProfile(props);
assert.deepEqual(r.plugins.tileIndicators, { enabled: true, settings: { highlightDestinationColor: "FF808080", highlightCurrentTile: true, currentTileBorderWidth: 1.5 } });
assert.equal(r.plugins.tileMarkers.settings.markerColor, "80FF0000");
assert.ok(r.data["tileMarkers.region_12613"].includes('"regionX":32'));
assert.equal(r.plugins.camera.enabled, false);
assert.deepEqual(r.report.find((x) => x.plugin === "Camera").skipped, ["Expand outer zoom limit"]);
console.log("import ok", r.report.filter((x) => x.status === "imported").length, "plugins");

// Window settings go to the client's config under RuneLite's own keys; a profile that sets the game
// size but not the resize type gets RuneLite's default for it, Keep game size.
const windowOnly = importProfile(parseProperties("runelite.gameSize=1280x720\n"));
assert.deepEqual(windowOnly.config, { "runelite.gameSize": "1280x720", "runelite.automaticResizeType": "KEEP_GAME_SIZE" });
const both = importProfile(parseProperties("runelite.gameSize=900x600\nrunelite.automaticResizeType=KEEP_WINDOW_SIZE\n"));
assert.deepEqual(both.config, { "runelite.gameSize": "900x600", "runelite.automaticResizeType": "KEEP_WINDOW_SIZE" });
const bad = importProfile(parseProperties("runelite.gameSize=wide\n"));
assert.deepEqual(bad.config, {});
assert.deepEqual(bad.report.find((x) => x.plugin === "Window settings").skipped, ["Game size"]);
assert.deepEqual(importProfile(props).config, {});
console.log("window settings import ok");
