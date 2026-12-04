import { ConfigGroup, ConfigItem } from "@runelite/client/config/ConfigItem";

/** Predicted Hits: a raider's thrown damage over their head, for the whole room. */
export const PredictedHitsConfig = ConfigGroup(
    "tobpredictedhits",
    {
        fontSize: ConfigItem({
            name: "Font Size",
            description: "The size of the number (Arial)",
            position: 0,
            range: { min: 8, max: 48 },
            default: 18,
        }),
        heightOffset: ConfigItem({
            name: "Height Offset",
            description: "How far above the player's head the number sits, in pixels",
            position: 1,
            range: { min: -100, max: 200 },
            default: 25,
        }),
        textColor: ConfigItem({
            name: "Color",
            description: "The number's colour",
            position: 2,
            color: true,
            alpha: true,
            default: 0xffffffff,
        }),
        duration: ConfigItem({
            name: "Duration (ms)",
            description: "How long the number shows; it fades over the last part",
            position: 3,
            range: { min: 300, max: 6000 },
            step: 100,
            default: 1800,
        }),
        showOwn: ConfigItem({
            name: "Show Your Own",
            description: "Show your own hits too, not only your teammates'",
            position: 4,
            default: true,
        }),
    },
);
