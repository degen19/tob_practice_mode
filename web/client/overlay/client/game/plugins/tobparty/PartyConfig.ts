import { ConfigGroup, ConfigItem } from "@runelite/client/config/ConfigItem";

/** RuneLite's Party config (group "party"): the parts the server feeds for the raid. */
export const PartyConfig = ConfigGroup(
    "party",
    {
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
