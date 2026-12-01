import { Color } from "@runelite/awt/Color";
import { type Dimension, Rectangle } from "@runelite/awt/Shapes";
import type { Graphics2D } from "@runelite/awt/Graphics2D";
import { BackgroundComponent } from "@runelite/client/ui/overlay/components/BackgroundComponent";
import { LineComponent } from "@runelite/client/ui/overlay/components/LineComponent";
import { GLGraphics2D } from "@runelite/client/ui/overlay/GLGraphics2D";
import { OverlayPanel } from "@runelite/client/ui/overlay/OverlayPanel";
import { OverlayPosition } from "@runelite/client/ui/overlay/OverlayPosition";
import { overlayFont } from "@runelite/client/ui/overlay/OverlayFonts";
import type { Tooltip, TooltipSource } from "@runelite/client/ui/overlay/tooltip/TooltipManager";
import { FONT_PLAIN_11 } from "../../../../ui/fonts";
import type { WidgetOverlay, WidgetOverlayDrawContext } from "../../ClientPluginManager";
import { isInfobox, isLiveOverlay } from "./roomData";
import type { RoomInfoBox, RoomTimers } from "./RoomTimers";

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

/** RuneLite's infobox size and gap (RuneLiteConfig.infoBoxSize, InfoBoxOverlay's GAP). */
const BOX_SIZE = 35;
const GAP = 1;

/**
 * The rooms' RoomInfoBox and TotalTimeInfoBox: one box per finished room, the boss's image over its time (green),
 * with the splits as the tooltip. A row of RuneLite infoboxes, top left.
 */
export class RoomInfoBoxOverlay implements WidgetOverlay {
    readonly movable = { name: "TobQolRoomInfoBoxes", position: OverlayPosition.TOP_LEFT };
    private drawn: { x: number; y: number; w: number; h: number; tooltip: string }[] = [];
    readonly tooltipSource: TooltipSource = () => this.tooltip();

    constructor(private readonly host: TimeOverlayHost) {}

    private boxes(): RoomInfoBox[] {
        if (!this.host.inRaid()) return [];
        const timers = this.host.timers;
        const out = isInfobox(this.host.displayRoomTimes()) ? [...timers.infoBoxes] : [];
        if (this.host.displayTotalTime() && timers.totalBox) out.push(timers.totalBox);
        return out;
    }

    signature(): string {
        return JSON.stringify(this.boxes().map((b) => [b.image, b.text]));
    }

    draw(context: WidgetOverlayDrawContext): { x: number; y: number; w: number; h: number }[] {
        const boxes = this.boxes();
        this.drawn = [];
        if (boxes.length === 0) return [];
        const width = boxes.length * BOX_SIZE + (boxes.length - 1) * GAP;
        const at = context.place(this, width, BOX_SIZE);
        if (!at) return [];
        const g = new GLGraphics2D(context, { x: at.x, y: at.y, scaleX: at.scaleX, scaleY: at.scaleY }, "infobox");
        const font = overlayFont("infobox");
        boxes.forEach((box, i) => {
            const x = i * (BOX_SIZE + GAP);
            const background = new BackgroundComponent();
            background.setRectangle(new Rectangle(x, 0, BOX_SIZE, BOX_SIZE));
            background.render(g);
            const image = context.itemImage?.(box.image, 1, 0);
            if (image) g.drawImage(image, x + Math.floor((BOX_SIZE - image.width) / 2), Math.floor((BOX_SIZE - image.height) / 2));
            g.setFont(font);
            const metrics = g.getFontMetrics(font);
            const tx = x + Math.floor((BOX_SIZE - metrics.stringWidth(box.text)) / 2);
            const ty = BOX_SIZE - 3;
            g.setColor(Color.BLACK);
            g.drawString(box.text, tx + 1, ty + 1);
            g.setColor(Color.GREEN);
            g.drawString(box.text, tx, ty);
            this.drawn.push({
                x: at.x + x * at.scaleX, y: at.y, w: BOX_SIZE * at.scaleX, h: BOX_SIZE * at.scaleY,
                tooltip: box.tooltip,
            });
        });
        return [{ x: at.x, y: at.y, w: width * at.scaleX, h: BOX_SIZE * at.scaleY }];
    }

    private tooltip(): Tooltip | undefined {
        const mouse = this.host.mouse();
        if (!mouse) return undefined;
        const hit = this.drawn.find((r) => mouse.x >= r.x && mouse.x < r.x + r.w && mouse.y >= r.y && mouse.y < r.y + r.h);
        return hit ? { text: hit.tooltip } : undefined;
    }
}
