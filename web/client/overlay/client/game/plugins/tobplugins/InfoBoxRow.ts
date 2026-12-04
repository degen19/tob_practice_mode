import { Color } from "@runelite/awt/Color";
import { Rectangle } from "@runelite/awt/Shapes";
import { BackgroundComponent } from "@runelite/client/ui/overlay/components/BackgroundComponent";
import { GLGraphics2D } from "@runelite/client/ui/overlay/GLGraphics2D";
import { overlayFont } from "@runelite/client/ui/overlay/OverlayFonts";
import { OverlayPosition } from "@runelite/client/ui/overlay/OverlayPosition";
import type { Tooltip, TooltipSource } from "@runelite/client/ui/overlay/tooltip/TooltipManager";
import type { WidgetOverlay, WidgetOverlayDrawContext } from "../ClientPluginManager";

export type InfoBox = { image: number; text: string; color: Color; tooltip: string };

/** RuneLite's infobox size and gap (RuneLiteConfig.infoBoxSize, InfoBoxOverlay's GAP). */
const BOX_SIZE = 35;
const GAP = 1;

/**
 * A row of RuneLite infoboxes, top left and movable: each an item image with its text along the bottom (shadowed,
 * in the box's colour) and a tooltip on hover. Add `tooltipSource` to the TooltipManager while it's in use.
 */
export class InfoBoxRow implements WidgetOverlay {
    readonly movable: { name: string; position: OverlayPosition };
    private drawn: { x: number; y: number; w: number; h: number; tooltip: string }[] = [];
    readonly tooltipSource: TooltipSource = () => this.tooltip();

    constructor(
        name: string,
        private readonly boxes: () => InfoBox[],
        private readonly mouse: () => { x: number; y: number } | undefined,
    ) {
        this.movable = { name, position: OverlayPosition.TOP_LEFT };
    }

    signature(): string {
        return JSON.stringify(this.boxes().map((b) => [b.image, b.text, b.color.getRGB()]));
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
            g.setColor(box.color);
            g.drawString(box.text, tx, ty);
            this.drawn.push({ x: at.x + x * at.scaleX, y: at.y, w: BOX_SIZE * at.scaleX, h: BOX_SIZE * at.scaleY, tooltip: box.tooltip });
        });
        return [{ x: at.x, y: at.y, w: width * at.scaleX, h: BOX_SIZE * at.scaleY }];
    }

    private tooltip(): Tooltip | undefined {
        const mouse = this.mouse();
        if (!mouse) return undefined;
        const hit = this.drawn.find((r) => mouse.x >= r.x && mouse.x < r.x + r.w && mouse.y >= r.y && mouse.y < r.y + r.h);
        return hit ? { text: hit.tooltip } : undefined;
    }
}
