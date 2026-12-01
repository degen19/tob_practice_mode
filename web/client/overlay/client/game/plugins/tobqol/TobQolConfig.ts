import { ConfigGroup, ConfigItem } from "@runelite/client/config/ConfigItem";

export const HP_DISPLAY_TYPES = { OFF: "OFF", PERCENT: "PERCENT", HITPOINTS: "HITPOINTS" } as const;
export const FONT_TYPES = {
    REGULAR: "REGULAR", BOLD: "BOLD", SMALL: "SMALL", ARIAL: "ARIAL", CAMBRIA: "CAMBRIA",
    ROCKWELL: "ROCKWELL", SEGOE_UI: "SEGOE_UI", TIMES_NEW_ROMAN: "TIMES_NEW_ROMAN", VERDANA: "VERDANA",
} as const;
export const FONT_STYLES = { PLAIN: "PLAIN", BOLD: "BOLD", ITALIC: "ITALIC", BOLD_ITALICIZED: "BOLD_ITALICIZED" } as const;

const MAIDEN = "maidenSection";
const NYLO = "nyloSection";
const XARPUS = "xarpusSection";
const VERZIK = "verzikSection";
const FONT = "fontSection";

/** ToB QoL (damencs/tob-qol): the group, keys, names, defaults and order of the settings ported so far. */
export const TobQolConfig = ConfigGroup(
    "tobqol",
    {
        maidenCrabHPDisplayType: ConfigItem({
            name: "Display Crabs Health",
            description: "- Displays the hitpoints percentage or the hitpoints of each alive Nylocas Matomenos",
            section: MAIDEN,
            position: 1,
            enum: HP_DISPLAY_TYPES,
            enumLabels: { OFF: "Off", PERCENT: "Percent", HITPOINTS: "Hitpoints" },
            default: "OFF",
        }),
        maidenCrabProcDisplay: ConfigItem({
            name: "Display Crab Proc",
            description: "- Displays what proc a crab is from in the overlay",
            section: MAIDEN,
            position: 2,
            default: false,
        }),
        maiden70sColor: ConfigItem({
            name: "70s Crab Color",
            description: "Crab health color for 70s crabs",
            section: MAIDEN,
            position: 3,
            color: true,
            alpha: true,
            default: 0xffffffff,
        }),
        maiden50sColor: ConfigItem({
            name: "50s Crab Color",
            description: "Crab health color for 50s crabs",
            section: MAIDEN,
            position: 4,
            color: true,
            alpha: true,
            default: 0xffffffff,
        }),
        maiden30sColor: ConfigItem({
            name: "30s Crab Color",
            description: "Crab overlay color for 30s crabs",
            section: MAIDEN,
            position: 5,
            color: true,
            alpha: true,
            default: 0xffffffff,
        }),
        nyloInstanceTimer: ConfigItem({
            name: "Instance Timer",
            description: "- Displays the tick cycle for Nylocas' instance",
            section: NYLO,
            position: 11,
            default: false,
        }),
        xarpusInstanceTimer: ConfigItem({
            name: "Instance Timer",
            description: "- Displays Xarpus's tick cycle for the initial exhumed spawn. Enter on 0 to start exhumeds as soon as possible.",
            section: XARPUS,
            position: 1,
            default: false,
        }),
        verzikReds: ConfigItem({
            name: "Verzik Reds Health Overlay",
            description: "- Displays the health of red crabs during Verzik",
            section: VERZIK,
            position: 1,
            default: false,
        }),
        fontType: ConfigItem({
            name: "Font Type",
            description: "Dynamically change the font for all ToB QoL Overlays",
            section: FONT,
            position: 1,
            enum: FONT_TYPES,
            enumLabels: {
                REGULAR: "RS Regular", BOLD: "RS Bold", SMALL: "RS Small", ARIAL: "Arial", CAMBRIA: "Cambria",
                ROCKWELL: "Rockwell", SEGOE_UI: "Segoe Ui", TIMES_NEW_ROMAN: "Times New Roman", VERDANA: "Verdana",
            },
            default: "REGULAR",
        }),
        fontStyle: ConfigItem({
            name: "Font Style",
            description: "Dynamically change the font style for all ToB QoL Overlays<br>* This will not alter the base RS font styles",
            section: FONT,
            position: 2,
            enum: FONT_STYLES,
            enumLabels: { PLAIN: "Plain", BOLD: "Bold", ITALIC: "Italic", BOLD_ITALICIZED: "Bold & Italic" },
            default: "PLAIN",
        }),
        fontSize: ConfigItem({
            name: "Font Size",
            description: "Dynamically change the font size for all ToB QoL Overlays<br>* This will not alter the base RS font styles",
            section: FONT,
            position: 3,
            range: { min: 12, max: 20 },
            default: 16,
        }),
        instanceTimerSize: ConfigItem({
            name: "Instance Timer Size",
            description: "Dynamically change the font size for all the Instance Timers<br>* This inherits the font type and style selected above<br>* This will not alter the base RS font styles",
            section: FONT,
            position: 3,
            range: { min: 12, max: 42 },
            default: 16,
        }),
        instanceTimerOffset: ConfigItem({
            name: "Instance Timer Offset",
            description: "Dynamically change the vertical offset for all the Instance Timers displayed over a character",
            section: FONT,
            position: 4,
            range: { min: -12, max: 12 },
            default: 0,
        }),
    },
    {
        sections: {
            maidenSection: { name: "The Maiden of Sugadinti", position: 2, closedByDefault: true },
            nyloSection: { name: "Nylocas", position: 4, closedByDefault: true },
            xarpusSection: { name: "Xarpus", position: 6, closedByDefault: true },
            verzikSection: { name: "Verzik Vitur", position: 7, closedByDefault: true },
            fontSection: { name: "Font Settings", position: 8, closedByDefault: true },
        },
    },
);
