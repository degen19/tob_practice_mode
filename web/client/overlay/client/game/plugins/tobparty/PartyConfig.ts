import { ConfigGroup, ConfigItem } from "@runelite/client/config/ConfigItem";
import { Keybind } from "@runelite/client/config/Keybind";

/** RuneLite's Party config (group "party"): the parts the server feeds for the raid. */
export const PartyConfig = ConfigGroup(
    "party",
    {
        pings: ConfigItem({
            name: "Pings",
            description: "Enables party pings.<br>To ping, hold the ping hotkey down and click on the tile you want to ping.",
            position: 1,
            default: true,
        }),
        sounds: ConfigItem({
            name: "Sound on ping",
            description: "Enables sound notification on party ping.",
            position: 2,
            default: true,
        }),
        pingHotkey: ConfigItem({
            name: "Ping hotkey",
            description: "Key to hold to send a tile ping.<br>To ping, hold the ping hotkey down and click on the tile you want to ping.",
            position: 4,
            keybind: true,
            default: Keybind.NOT_SET,
        }),
        statusOverlayVeng: ConfigItem({
            name: "Show vengeance",
            description: "Show vengeance status (active/inactive) of party members on the player model.",
            position: 105,
            section: "statusOverlay",
            default: true,
        }),
        statusOverlayRenderSelf: ConfigItem({
            name: "Show on self",
            description: "Show above activated status overlays on your local player.",
            position: 106,
            section: "statusOverlay",
            default: true,
        }),
    },
    { sections: { statusOverlay: { name: "Player status overlay", position: 100 } } },
);
