import { Color } from "@runelite/awt/Color";
import type { Dimension } from "@runelite/awt/Shapes";
import type { Graphics2D } from "@runelite/awt/Graphics2D";
import { LineComponent } from "@runelite/client/ui/overlay/components/LineComponent";
import { OverlayPanel } from "@runelite/client/ui/overlay/OverlayPanel";
import { OverlayPosition } from "@runelite/client/ui/overlay/OverlayPosition";
import { FONT_PLAIN_11 } from "../../../../ui/fonts";
import { type InfoBox, InfoBoxRow } from "../../tobplugins/InfoBoxRow";
import { isInfobox, isLiveOverlay } from "./roomData";
import type { RoomTimers } from "./RoomTimers";

export type TimeOverlayHost = {
    readonly timers: RoomTimers;
    inRaid(): boolean;
    displayRoomTimes(): string;
    displayTimeSplitDifferences(): boolean;
    shrunkLiveTimerDesign(): boolean;
    displayTotalTime(): boolean;
    mouse(): { x: number; y: number } | undefined;
};

/** RoomTimeOverlay: the room's live time and its splits, top left. */
export class RoomTimeOverlay extends OverlayPanel {
    constructor(private readonly host: TimeOverlayHost) {
        super("RoomTimeOverlay", OverlayPosition.TOP_LEFT);
    }

    render(graphics: Graphics2D): Dimension | null {
        if (!isLiveOverlay(this.host.displayRoomTimes()) || !this.host.inRaid()) return null;
        if (this.host.shrunkLiveTimerDesign()) graphics.setFont({ id: FONT_PLAIN_11, scale: 1 });
        for (const line of this.host.timers.data.lines(this.host.displayTimeSplitDifferences())) {
            this.panelComponent.getChildren().push(LineComponent.builder().left(line.left).right(line.right).build());
        }
        return super.render(graphics);
    }
}

/** The rooms' RoomInfoBox and TotalTimeInfoBox: one box per finished room, the boss's image over its time (green). */
export class RoomInfoBoxOverlay extends InfoBoxRow {
    constructor(host: TimeOverlayHost) {
        super("TobQolRoomInfoBoxes", () => RoomInfoBoxOverlay.boxes(host), () => host.mouse());
    }

    private static boxes(host: TimeOverlayHost): InfoBox[] {
        if (!host.inRaid()) return [];
        const timers = host.timers;
        const out = isInfobox(host.displayRoomTimes()) ? [...timers.infoBoxes] : [];
        if (host.displayTotalTime() && timers.totalBox) out.push(timers.totalBox);
        return out.map((b) => ({ image: b.image, text: b.text, color: Color.GREEN, tooltip: b.tooltip }));
    }
}
