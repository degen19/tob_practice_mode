import { ConfigGroup, ConfigItem } from "@runelite/client/config/ConfigItem";

export const ObjectMarkerNamesConfig = ConfigGroup("objectmarkernames", {
    showObjectNames: ConfigItem({
        name: "Name unlabelled markers",
        description: "Shows the object's name on Object Markers that have no label of their own.",
        position: 0,
        default: true,
    }),
    useMarkerColor: ConfigItem({
        name: "Use marker color",
        description: "Draws each label in its marker's border color instead of the label color.",
        position: 1,
        default: true,
    }),
    labelColor: ConfigItem({
        name: "Label color",
        description: "The labels' color when they don't use the marker's color.",
        position: 2,
        color: true,
        default: 0xffffffff,
    }),
});
