import { ConfigGroup, ConfigItem } from "@runelite/client/config/ConfigItem";
import { Keybind } from "@runelite/client/config/Keybind";

export const NYLOER_FONTS = {
    REGULAR: "REGULAR", ARIAL: "ARIAL", CAMBRIA: "CAMBRIA", ROCKWELL: "ROCKWELL", SEGOE_UI: "SEGOE_UI",
    TIMES_NEW_ROMAN: "TIMES_NEW_ROMAN", VERDANA: "VERDANA", DIALOG: "DIALOG", RUNESCAPE: "RUNESCAPE",
} as const;
export const NYLOER_FONT_LABELS = {
    REGULAR: "RS Regular", ARIAL: "Arial", CAMBRIA: "Cambria", ROCKWELL: "Rockwell", SEGOE_UI: "Segoe Ui",
    TIMES_NEW_ROMAN: "Times New Roman", VERDANA: "Verdana", DIALOG: "DIALOG", RUNESCAPE: "RuneScape",
};

/** Nyloer (EIKOOT/nyloer, Plugin Hub commit 9b400ec): its group, keys, names, defaults and order. */
export const NyloerConfig = ConfigGroup(
    "nyloer",
    {
        showNylocasSymbol: ConfigItem({ name: 'Show Nylocas Symbol', description: 'Displays selected symbol instead of wave.', section: "generalSettings", position: 0, default: true }),
        meleeNylocasSymbol: ConfigItem({ name: 'Melee Symbol', description: 'Symbol of melee nylocas.', section: "generalSettings", position: 1, default: 'I' }),
        rangeNylocasSymbol: ConfigItem({ name: 'Range Symbol', description: 'Symbol of range nylocas.', section: "generalSettings", position: 2, default: 'T' }),
        mageNylocasSymbol: ConfigItem({ name: 'Mage Symbol', description: 'Symbol of mage nylocas.', section: "generalSettings", position: 3, default: 'H' }),
        showNylocasWave: ConfigItem({ name: 'Show Nylocas Wave', description: 'Display wave on nylocas. "Show nylocas symbol" must be disabled.', section: "generalSettings", position: 4, default: false }),
        wavePrefix: ConfigItem({ name: 'Wave Spawn Prefix', description: 'Prefix for spawned nylocas from waves.', section: "generalSettings", position: 5, default: '' }),
        splitPrefix: ConfigItem({ name: 'Split Spawn Prefix', description: 'Prefix for spawned nylocas from splits.', section: "generalSettings", position: 6, default: 's' }),
        tileHighlightWidth: ConfigItem({ name: "Tile Highlight Width", description: "Tile highlight width", section: "generalSettings", position: 7, step: 0.1, default: 2 }),
        fontsType: ConfigItem({ name: "Font Type", description: "Nylocas wave number font type.", section: "fontsSettings", position: 0, enum: NYLOER_FONTS, enumLabels: NYLOER_FONT_LABELS, default: "ARIAL" }),
        fontsBold: ConfigItem({ name: 'Bold', description: 'Nylocas wave number fonts will be bold.', section: "fontsSettings", position: 1, default: true }),
        fontsSize: ConfigItem({ name: "Font Size", description: "Nylocas wave number size.", section: "fontsSettings", position: 2, default: 12 }),
        splitFontsType: ConfigItem({ name: "Split Font Type", description: "Nylocas wave number font type (split)", section: "fontsSettings", position: 3, enum: NYLOER_FONTS, enumLabels: NYLOER_FONT_LABELS, default: "ARIAL" }),
        splitFontsBold: ConfigItem({ name: 'Split Bold', description: 'Nylocas wave number fonts will be bold (split)', section: "fontsSettings", position: 4, default: true }),
        splitFontsSize: ConfigItem({ name: "Split Font Size", description: "Nylocas wave number size (split)", section: "fontsSettings", position: 5, default: 12 }),
        meleeNylocasColor: ConfigItem({ name: 'Melee Color', description: 'Color of melee nylocas.', section: "fontsSettings", position: 6, color: true, alpha: true, default: 0xffffffff }),
        meleeNylocasOutlineColor: ConfigItem({ name: 'Melee Outline Color', description: 'Outline color of melee nylocas.', section: "fontsSettings", position: 7, color: true, alpha: true, default: 0xff000000 }),
        rangeNylocasColor: ConfigItem({ name: 'Range Color', description: 'Color of range nylocas.', section: "fontsSettings", position: 8, color: true, alpha: true, default: 0xff00ff00 }),
        rangeNylocasOutlineColor: ConfigItem({ name: 'Range Outline Color', description: 'Outline color of range nylocas.', section: "fontsSettings", position: 9, color: true, alpha: true, default: 0xff000000 }),
        mageNylocasColor: ConfigItem({ name: 'Mage Color', description: 'Color of mage nylocas.', section: "fontsSettings", position: 10, color: true, alpha: true, default: 0xff00ffff }),
        mageNylocasOutlineColor: ConfigItem({ name: 'Mage Outline Color', description: 'Outline color of mage nylocas.', section: "fontsSettings", position: 11, color: true, alpha: true, default: 0xff000000 }),
        makeDarkerHotkey: ConfigItem({ name: "Make Darker Hotkey", description: "Makes color darker for present nylocas in the room.", section: "fontsSettings", position: 12, keybind: true, default: Keybind.NOT_SET }),
        darkerEntries: ConfigItem({ name: "", description: "", hidden: true, default: "" }),
        darkerPresets: ConfigItem({ name: "", description: "", hidden: true, default: "" }),
        selectedDarkerPreset: ConfigItem({ name: "", description: "", hidden: true, default: "" }),
        customFontConfig: ConfigItem({ name: 'Font config', description: 'Config settings wave:melee/range/mage:color', section: "fontsSettings", position: 15, default: '0:mage:#00FFFF' }),
        mageRoleSwaps: ConfigItem({ name: "Mage Swaps", description: "Custom swaps for mage role", section: "roleSwapperSettings", position: 0, textArea: true, default: "attack,nylocas ischyros*260*\nattack,nylocas ischyros*162*\nattack,nylocas toxobolos*260*\nattack,nylocas toxobolos*162*\nattack,nylocas hagios*260*\nattack,nylocas hagios*162*" }),
        mageRoleShiftSwaps: ConfigItem({ name: "Mage Shift Swaps", description: "Custom shift swaps for mage role", section: "roleSwapperSettings", position: 1, textArea: true, default: "/walk here,*\n/attack,nylocas hagios*162*" }),
        mageHighlightMageTiles: ConfigItem({ name: "Highlight Mage Tiles", description: "Highlights mage nylo tiles when mage role is selected.", section: "roleSwapperSettings", position: 2, default: false }),
        mageHighlightRangeTiles: ConfigItem({ name: "Highlight Range Tiles", description: "Highlights range nylo tiles when mage role is selected.", section: "roleSwapperSettings", position: 3, default: false }),
        mageHighlightMeleeTiles: ConfigItem({ name: "Highlight Melee Tiles", description: "Highlights melee nylo tiles when mage role is selected.", section: "roleSwapperSettings", position: 4, default: false }),
        rangeRoleSwaps: ConfigItem({ name: "Range Swaps", description: "Custom swaps for range role", section: "roleSwapperSettings", position: 5, textArea: true, default: "attack,nylocas ischyros*260*\nattack,nylocas ischyros*162*\nattack,nylocas hagios*260*\nattack,nylocas hagios*162*\nattack,nylocas toxobolos*260*\nattack,nylocas toxobolos*162*" }),
        rangeRoleShiftSwaps: ConfigItem({ name: "Range Shift Swaps", description: "Custom shift swaps for range role", section: "roleSwapperSettings", position: 6, textArea: true, default: "/walk here,*\n/attack,nylocas toxobolos*162*" }),
        rangeHighlightMageTiles: ConfigItem({ name: "Highlight Mage Tiles", description: "Highlights mage nylo tiles when range role is selected.", section: "roleSwapperSettings", position: 7, default: false }),
        rangeHighlightRangeTiles: ConfigItem({ name: "Highlight Range Tiles", description: "Highlights range nylo tiles when range role is selected.", section: "roleSwapperSettings", position: 8, default: false }),
        rangeHighlightMeleeTiles: ConfigItem({ name: "Highlight Melee Tiles", description: "Highlights melee nylo tiles when range role is selected.", section: "roleSwapperSettings", position: 9, default: false }),
        meleeRoleSwaps: ConfigItem({ name: "Melee Swaps", description: "Custom swaps for melee role", section: "roleSwapperSettings", position: 10, textArea: true, default: "attack,nylocas hagios*269*\nattack,nylocas hagios*162*\nattack,nylocas toxobolos*260*\nattack,nylocas toxobolos*162*\nattack,nylocas ischyros*260*\nattack,nylocas ischyros*162*" }),
        meleeRoleShiftSwaps: ConfigItem({ name: "Melee Shift Swaps", description: "Custom shift swaps for melee role", section: "roleSwapperSettings", position: 11, textArea: true, default: "/walk here,*\n/attack,nylocas ischyros*162*" }),
        meleeHighlightMageTiles: ConfigItem({ name: "Highlight Mage Tiles", description: "Highlights mage nylo tiles when melee role is selected.", section: "roleSwapperSettings", position: 12, default: false }),
        meleeHighlightRangeTiles: ConfigItem({ name: "Highlight Range Tiles", description: "Highlights range nylo tiles when melee role is selected.", section: "roleSwapperSettings", position: 13, default: false }),
        meleeHighlightMeleeTiles: ConfigItem({ name: "Highlight Melee Tiles", description: "Highlights melee nylo tiles when melee role is selected.", section: "roleSwapperSettings", position: 14, default: false }),
        customRoleSwaps: ConfigItem({ name: "Custom Swaps", description: "Custom swaps for Custom role", section: "roleSwapperSettings", position: 15, textArea: true, default: "attack,nylocas toxobolos*260*\nattack,nylocas toxobolos*162*\nattack,nylocas hagios*260*\nattack,nylocas hagios*162*\nattack,nylocas ischyros*260*\nattack,nylocas ischyros*162*" }),
        customRoleShiftSwaps: ConfigItem({ name: "Custom Shift Swaps", description: "Custom shift swaps for Custom role", section: "roleSwapperSettings", position: 16, textArea: true, default: "/walk here,*\n/attack,nylocas hagios*162*" }),
        customHighlightMageTiles: ConfigItem({ name: "Highlight Mage Tiles", description: "Highlights mage nylo tiles when custom role is selected.", section: "roleSwapperSettings", position: 17, default: false }),
        customHighlightRangeTiles: ConfigItem({ name: "Highlight Range Tiles", description: "Highlights range nylo tiles when custom role is selected.", section: "roleSwapperSettings", position: 18, default: false }),
        customHighlightMeleeTiles: ConfigItem({ name: "Highlight Melee Tiles", description: "Highlights melee nylo tiles when custom role is selected.", section: "roleSwapperSettings", position: 19, default: false }),
        displayMageTilesAsTrueTiles: ConfigItem({ name: "True tiles for mage", description: "True tiles will be displayed for magers", section: "roleSwapperSettings", position: 20, default: false }),
        displayRangeTilesAsTrueTiles: ConfigItem({ name: "True tiles for range", description: "True tiles will be displayed for rangers", section: "roleSwapperSettings", position: 21, default: false }),
        displayMeleeTilesAsTrueTiles: ConfigItem({ name: "True tiles for melees", description: "True tiles will be displayed for melees", section: "roleSwapperSettings", position: 22, default: false }),
        previousRole: ConfigItem({ name: "", description: "", hidden: true, default: "" }),
    },
    {
        sections: {
            generalSettings: { name: "General Settings", position: 0, closedByDefault: false },
            fontsSettings: { name: "Font Settings", position: 2, closedByDefault: true },
            roleSwapperSettings: { name: "Role Swapper", position: 3, closedByDefault: true },
        },
    },
);
