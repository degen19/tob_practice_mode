import { overlayFont } from "@runelite/client/ui/overlay/OverlayFonts";
import { drawTextGL } from "../../../widgets/components/TextRenderer";
import type { WidgetOverlay, WidgetOverlayDrawContext } from "../ClientPluginManager";
import type { ObjectMarkerNamesPlugin } from "./ObjectMarkerNamesPlugin";

type Text = { text: string; x: number; y: number; color: number };

/** Each Object Marker's label at the centre of the object's footprint, as Ground Markers draws its labels. */
export class ObjectMarkerNamesOverlay implements WidgetOverlay {
    readonly drawBelowWidgets = true;
    private texts?: Text[];

    constructor(private readonly plugin: ObjectMarkerNamesPlugin) {}

    signature(): string {
        this.texts = this.plugin.labelPositions();
        if (this.texts.length === 0) return "";
        return JSON.stringify(this.texts.map((t) => [t.text, Math.round(t.x), Math.round(t.y), t.color]));
    }

    draw(context: WidgetOverlayDrawContext): { x: number; y: number; w: number; h: number }[] {
        const texts = this.texts ?? this.plugin.labelPositions();
        this.texts = undefined;
        const { id: fontId, scale } = overlayFont("dynamic");
        let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
        for (const t of texts) {
            const font = context.fontLoader(fontId);
            const w = (font ? font.measure(t.text) : t.text.length * 7) * scale;
            const h = 16 * scale;
            const x = t.x - w / 2;
            drawTextGL(context.renderer, context.fontLoader, t.text, x - 2, t.y - h + 3 * scale, w + 4, h, fontId,
                t.color & 0xffffff, 1, 2, true, 1, undefined, scale, scale);
            minX = Math.min(minX, x); minY = Math.min(minY, t.y - h);
            maxX = Math.max(maxX, x + w); maxY = Math.max(maxY, t.y + 4 * scale);
        }
        return Number.isFinite(minX) ? [{ x: minX, y: minY, w: maxX - minX, h: maxY - minY }] : [];
    }
}
