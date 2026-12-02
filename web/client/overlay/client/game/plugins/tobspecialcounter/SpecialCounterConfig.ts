import { ConfigGroup, ConfigItem } from "@runelite/client/config/ConfigItem";

const threshold = (name: string, position: number) =>
    ConfigItem({ name, description: `Threshold for ${name} (0 to disable).`, position, range: { min: 0, max: 1000 }, default: 0 });

/** RuneLite's Special Attack Counter: its group, keys, names and defaults. Its Notification item is an on/off switch. */
export const SpecialCounterConfig = ConfigGroup("specialcounter", {
    thresholdNotification: ConfigItem({
        name: "Threshold notifications",
        description: "Sends a notification when your special attack counter exceeds the threshold.",
        position: 0,
        default: false,
    }),
    specDropMisses: ConfigItem({
        name: "Spec drop misses",
        description: "Draws an overlay over the player when a special attack misses.",
        position: 1,
        default: false,
    }),
    specDrops: ConfigItem({
        name: "Spec drops",
        description: "Draws an overlay over the player when a special attack hits.",
        position: 1,
        default: true,
    }),
    specDropColor: ConfigItem({
        name: "Spec drop color",
        description: "Text color for spec drops.",
        position: 2,
        color: true,
        default: 0xffffffff,
    }),
    defenceDrainInfobox: ConfigItem({
        name: "Show defence drain infobox",
        description: "If infoboxes are enabled, adds a defence drain percentage infobox for Dragon warhammer and Elder maul.",
        position: 3,
        default: true,
    }),
    infobox: ConfigItem({
        name: "Infobox",
        description: "Adds an infobox counting special attacks.",
        position: 3,
        default: true,
    }),
    dragonWarhammerThreshold: threshold("Dragon warhammer", 10),
    elderMaulThreshold: threshold("Elder maul", 15),
    arclightThreshold: threshold("Arclight", 20),
    darklightThreshold: threshold("Darklight", 30),
    emberlightThreshold: threshold("Emberlight", 31),
    bandosGodswordThreshold: threshold("Bandos godsword", 40),
    bulwarkThreshold: threshold("Dinh's bulwark", 50),
    ayakThreshold: threshold("Eye of Ayak", 60),
});
