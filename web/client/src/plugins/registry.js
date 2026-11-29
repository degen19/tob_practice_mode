// The browser client's plugins: OpenScim's default set first, each with the RuneLite plugin it
// stands in for. `runelite` names the config group and the plugin's enable key (runelite.<key>);
// an option's `rl` is its RuneLite keyName, so a profile export carries over by name. Plugins from
// the Plugin Hub have no `runelite` entry until their keys are checked against the plugin's source.

const bool = (key, label, def, rl = key) => ({ key, label, type: "boolean", default: def, rl });
const color = (key, label, def, rl = key) => ({ key, label, type: "color", default: def, rl });
const int = (key, label, def, min, max, rl = key) => ({ key, label, type: "number", default: def, min, max, rl });
const real = (key, label, def, min, max, rl = key) => ({ key, label, type: "real", default: def, min, max, rl });

/**
 * The client's own settings that RuneLite keeps in its `runelite` group. They import into the
 * client's config under the same group and key (CONFIG_STORAGE_PREFIX), not as a plugin. An
 * option's `rlDefault` is what RuneLite uses when its profile doesn't store the key, where that
 * differs from the browser's default.
 */
export const CORE_SETTINGS = [
  {
    key: "window",
    label: "Window settings",
    runelite: { group: "runelite" },
    options: [
      { key: "gameSize", label: "Game size", type: "dimension", default: "765x503", rl: "gameSize" },
      {
        key: "automaticResizeType",
        label: "Resize type",
        type: "select",
        choices: ["KEEP_WINDOW_SIZE", "KEEP_GAME_SIZE"],
        default: "KEEP_WINDOW_SIZE",
        rlDefault: "KEEP_GAME_SIZE",
        rl: "automaticResizeType",
      },
    ],
  },
];

export const PLUGINS = [
  {
    key: "tileIndicators",
    label: "Tile Indicators",
    enabledByDefault: false,
    runelite: { group: "tileindicators", plugin: "tileindicatorsplugin" },
    options: [
      bool("highlightDestinationTile", "Highlight destination tile", true),
      color("highlightDestinationColor", "Destination colour", "FF808080"),
      color("destinationTileFillColor", "Destination fill", "32000000"),
      real("destinationTileBorderWidth", "Destination border width", 2, 0, 10),
      bool("highlightHoveredTile", "Highlight hovered tile", false),
      color("highlightHoveredColor", "Hovered colour", "00000000"),
      color("hoveredTileFillColor", "Hovered fill", "32000000"),
      real("hoveredTileBorderWidth", "Hovered border width", 2, 0, 10),
      bool("highlightCurrentTile", "Highlight true tile", false),
      color("highlightCurrentColor", "True tile colour", "FF00FFFF"),
      color("currentTileFillColor", "True tile fill", "32000000"),
      real("currentTileBorderWidth", "True tile border width", 2, 0, 10),
    ],
  },
  {
    key: "tileMarkers",
    label: "Tile Markers",
    enabledByDefault: true,
    runelite: { group: "groundMarker", plugin: "groundmarkerplugin", data: /^region_\d+$/ },
    options: [
      color("markerColor", "Tile colour", "FFFFFF00"),
      bool("drawOnMinimap", "Draw tiles on minimap", false),
      real("borderWidth", "Border width", 2, 0, 10),
      int("fillOpacity", "Fill opacity", 50, 0, 255),
    ],
  },
  {
    key: "npcHighlights",
    label: "NPC Highlights",
    enabledByDefault: true,
    runelite: { group: "npcindicators", plugin: "npcindicatorsplugin" },
    options: [
      bool("highlightHull", "Highlight hull", true),
      bool("highlightTile", "Highlight tile", false),
      bool("highlightTrueTile", "Highlight true tile", false),
      bool("highlightSouthWestTile", "Highlight south west tile", false),
      bool("highlightSouthWestTrueTile", "Highlight south west true tile", false),
      bool("highlightOutline", "Highlight outline", false),
      color("npcColor", "Highlight colour", "FF00FFFF"),
      color("fillColor", "Fill colour", "1400FFFF"),
      real("borderWidth", "Border width", 2, 0, 10),
      int("outlineFeather", "Outline feather", 0, 0, 4),
      { key: "npcToHighlight", label: "NPCs to highlight", type: "text", default: "", rl: "npcToHighlight" },
      bool("ignoreDeadNpcs", "Ignore dead NPCs", true),
    ],
  },
  {
    key: "entityHider",
    label: "Entity Hider",
    enabledByDefault: false,
    runelite: { group: "entityhider", plugin: "entityhiderplugin" },
    options: [
      bool("hidePlayers", "Hide others", true),
      bool("hidePlayers2D", "Hide others' 2D", true),
      bool("hidePartyMembers", "Hide party members", false),
      bool("hideFriends", "Hide friends", false),
      bool("hideLocalPlayer", "Hide local player", false),
      bool("hideLocalPlayer2D", "Hide local player 2D", false),
      bool("hideNPCs", "Hide NPCs", false),
      bool("hideNPCs2D", "Hide NPCs 2D", false),
      bool("hidePets", "Hide others' pets", false),
      bool("hideAttackers", "Hide attackers", false),
      bool("hideProjectiles", "Hide projectiles", false),
      bool("hideDeadNpcs", "Hide dead NPCs", false),
      bool("hideThralls", "Hide thralls", false),
    ],
  },
  {
    key: "camera",
    label: "Camera",
    enabledByDefault: false,
    runelite: { group: "zoom", plugin: "cameraplugin" },
    options: [
      bool("inner", "Expand inner zoom limit", false),
      int("outerLimit", "Expand outer zoom limit", 0, -400, 400),
      bool("relaxCameraPitch", "Expand pitch limit", false),
      int("zoomIncrement", "Zoom speed", 25, 0, 200),
      bool("disableCameraShake", "Disable camera shake", false),
      bool("rightClickMovesCamera", "Right-click moves camera", false),
      bool("middleClickMenu", "Middle-button opens menu", false),
      bool("invertYaw", "Invert yaw", false),
      bool("invertPitch", "Invert pitch", false),
    ],
  },
  {
    key: "antiDrag",
    label: "Anti Drag",
    enabledByDefault: false,
    runelite: { group: "antiDrag", plugin: "antidragplugin" },
    options: [
      int("dragDelay", "Drag delay (client ticks)", 30, 0, 1000),
      bool("onShiftOnly", "Require Shift to drag", true),
      bool("disableOnCtrl", "Ctrl to drag immediately", false),
    ],
  },
  {
    key: "statusBars",
    label: "Status Bars",
    enabledByDefault: false,
    runelite: { group: "statusbars", plugin: "statusbarsplugin" },
    options: [
      bool("enableCounter", "Show values", false),
      bool("enableSkillIcon", "Show icons", true),
      bool("enableRestorationBars", "Show restores", true),
      int("hideAfterCombatDelay", "Hide after combat delay", 0, 0, 1000),
    ],
  },
  {
    key: "prayer",
    label: "Prayer",
    enabledByDefault: true,
    runelite: { group: "prayer", plugin: "prayerplugin" },
    options: [
      { key: "prayerFlickLocation", label: "Pray flick location", type: "select", default: "NONE", rl: "prayerFlickLocation",
        choices: ["NONE", "PRAYER_ORB", "PRAYER_BAR", "BOTH"] },
      color("prayerFlickColor", "Pray flick colour", "FF00FFFF"),
      bool("prayerFlickAlwaysOn", "Never hide pray flick", false),
      bool("showPrayerBar", "Show prayer bar", false),
      bool("prayerBarHideIfNotPraying", "Hide bar while prayer is inactive", true),
    ],
  },
  {
    key: "xpDrops",
    label: "XP Drops",
    enabledByDefault: true,
    runelite: { group: "xpdrop", plugin: "xpdropplugin" },
    options: [
      bool("hideSkillIcons", "Hide skill icons", false),
      color("standardColor", "Standard colour", "FF1580AD"),
      int("fakeXpDropDelay", "Fake XP drop delay", 0, 0, 1000),
    ],
  },
  {
    key: "skybox",
    label: "Skybox",
    enabledByDefault: false,
    runelite: { group: "skybox", plugin: "skyboxplugin" },
    options: [
      color("customOverworldColor", "Overworld colour", "00000000"),
      color("customOtherColor", "Other colour", "00000000"),
    ],
  },
  {
    key: "stretchedMode",
    label: "Stretched Mode",
    enabledByDefault: false,
    runelite: { group: "stretchedmode", plugin: "stretchedmodeplugin" },
    options: [
      bool("keepAspectRatio", "Keep aspect ratio", false),
      bool("integerScaling", "Integer scaling", false),
      int("scalingFactor", "Resizable scaling", 50, 0, 100),
    ],
  },
  {
    key: "interfaceStyles",
    label: "Interface Styles",
    enabledByDefault: false,
    runelite: { group: "interfaceStyles", plugin: "interfacestylesplugin" },
    options: [
      bool("hdHealthBars", "High detail health bars", false),
      bool("hdMenu", "High detail menu", false),
      int("menuAlpha", "Menu alpha", 255, 0, 255),
    ],
  },
  {
    key: "inventoryTags",
    label: "Inventory Tags",
    enabledByDefault: false,
    runelite: { group: "inventorytags", plugin: "inventorytagsplugin", data: /^tag_\d+$/ },
    options: [
      bool("showTagOutline", "Outline", true),
      bool("tagUnderline", "Underline", false),
      bool("tagFill", "Fill", false),
      int("fillOpacity", "Fill opacity", 50, 0, 255),
    ],
  },
  ...[
    ["tickCounter", "Tick Counter"],
    ["tickMetronome", "Tick Audio Metronome"],
    ["attackTimerMetronome", "Attack Timer Metronome"],
    ["attackRanges", "Attack Ranges"],
    ["defenceTracker", "Defence Tracker"],
    ["projectileOverride", "Projectile Override"],
    ["blindfold", "Blindfold"],
    ["bossHealthBar", "Boss Health Bar"],
    ["compactOrbs", "Compact Orbs"],
    ["customMenuSwaps", "Custom Menu Swaps"],
    ["dpsOverlay", "DPS Overlay"],
    ["instantInventory", "Instant Inventory"],
    ["lineMarkers", "Line Markers"],
    ["prayerFlickHelper", "Prayer Flick Helper"],
    ["tileGrid", "Tile Grid"],
    ["npcClickbox", "NPC Clickbox"],
  ].map(([key, label]) => ({ key, label, enabledByDefault: false, options: [] })),
];

export const STORAGE_PREFIX = "tobpractice.plugin.";
export const CONFIG_STORAGE_PREFIX = "rl.config.";
export const DATA_STORAGE_PREFIX = "tobpractice.data.";
