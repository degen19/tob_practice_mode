import { ConfigGroup, ConfigItem } from "@runelite/client/config/ConfigItem";

/** RuneLite's Anti Drag: its group, keys, names and defaults (the drag settings it has; the cursor ones it doesn't). */
export const AntiDragConfig = ConfigGroup("antiDrag", {
    alwaysOn: ConfigItem({
        name: "Always On",
        description: "Makes the anti-drag always active and disables the hotkey toggle",
        position: 1,
        default: true,
    }),
    dragDelay: ConfigItem({
        name: "Drag Delay",
        description: "Configures the inventory drag delay in client ticks (20ms)",
        position: 3,
        range: { min: 0, max: 600 },
        default: 30,
    }),
    disableOnCtrl: ConfigItem({
        name: "Disable On Control Pressed",
        description: "Reset anti drag when holding control",
        position: 4,
        default: false,
    }),
});
