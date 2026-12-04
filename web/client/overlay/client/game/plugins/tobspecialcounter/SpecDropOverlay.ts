import { GLGraphics2D } from "@runelite/client/ui/overlay/GLGraphics2D";
import { FONT_BOLD_12 } from "../../../ui/fonts";
import { drawTextGL } from "../../../widgets/components/TextRenderer";
import type { WidgetOverlay, WidgetOverlayDrawContext } from "../ClientPluginManager";
import type { SpecialCounterPlugin } from "./SpecialCounterPlugin";

const PLAYER_LOGICAL_HEIGHT = 200;
/** PlayerInfoDrop as SpecialCounterPlugin makes it: 100 client cycles, rising from 100 to 400 over the head. */
const DURATION_MS = 2000;
const START_HEIGHT = 100;
const END_HEIGHT = 400;
const TEXT_BACKGROUND_SPRITE = 1358;
const IMAGE_SIZE = 24;
const FONT_SIZE = 16;

type Drop = { text: string; item: number; x: number; y: number };

/** Spec drops: the weapon's image and the damage over a hitsplat background, rising over whoever hit it. */
export class SpecDropOverlay implements WidgetOverlay {
    readonly drawBelowWidgets = true;
    private placed?: Drop[];
    private readonly images = new Map<number, HTMLCanvasElement>();

    constructor(private readonly plugin: SpecialCounterPlugin) {}

    signature(): string {
        this.placed = this.build(performance.now());
        if (this.placed.length === 0) return "";
        return JSON.stringify(this.placed.map((d) => [d.text, d.item, Math.round(d.x), Math.round(d.y)]));
    }

    private build(now: number): Drop[] {
        const plugin = this.plugin;
        const drops = plugin.drops;
        for (let i = drops.length - 1; i >= 0; i--) if (now - drops[i].at >= DURATION_MS) drops.splice(i, 1);
        if (!plugin.isStarted() || drops.length === 0 || plugin.config.specDrops() !== true) return [];
        const client: any = plugin.getClient();
        const geom = client.sceneGeometry;
        const players = client.playerEcs;
        if (!geom || !players) return [];
        const out: Drop[] = [];
        for (const d of drops) {
            const index = players.getIndexForServerId(d.serverIndex);
            if (index === undefined) continue;
            const progress = (now - d.at) / DURATION_MS;
            const z = PLAYER_LOGICAL_HEIGHT + START_HEIGHT + (END_HEIGHT - START_HEIGHT) * progress;
            const x = players.getX(index) / 128, y = players.getY(index) / 128, plane = players.getLevel(index) | 0;
            const p = geom.worldToScreen(x, geom.tileHeight(x, y, plane) - z / 128, y);
            if (p) out.push({ text: d.text, item: d.item, x: p[0], y: p[1] });
        }
        return out;
    }

    draw(context: WidgetOverlayDrawContext): { x: number; y: number; w: number; h: number }[] {
        const drops = this.placed ?? this.build(performance.now());
        this.placed = undefined;
        const color = Number(this.plugin.config.specDropColor()) & 0xffffff;
        const out: { x: number; y: number; w: number; h: number }[] = [];
        for (const d of drops) {
            const font = context.fontLoader(FONT_BOLD_12);
            const textW = font ? font.measure(d.text) : d.text.length * 7;
            const bg = context.sprite(TEXT_BACKGROUND_SPRITE);
            const bgW = bg?.w ?? textW + 6, bgH = bg?.h ?? FONT_SIZE;
            const total = IMAGE_SIZE + bgW;
            const left = Math.round(d.x - total / 2), top = Math.round(d.y - Math.max(IMAGE_SIZE, bgH));
            const image = this.image(context, d.item);
            if (image) new GLGraphics2D(context, { x: 0, y: 0, scaleX: 1, scaleY: 1 }).drawImage(image, left, top);
            const bx = left + IMAGE_SIZE, by = top + Math.round((IMAGE_SIZE - bgH) / 2);
            if (bg) context.renderer.drawTexture(bg, bx, by, bg.w, bg.h);
            drawTextGL(context.renderer, context.fontLoader, d.text, bx, by, bgW, bgH, FONT_BOLD_12, color, 1, 1, true, 1);
            out.push({ x: left, y: top, w: total, h: Math.max(IMAGE_SIZE, bgH) });
        }
        return out;
    }

    /** The weapon's item image at 24x24 (ImageUtil.resizeImage), made once. */
    private image(context: WidgetOverlayDrawContext, item: number): HTMLCanvasElement | undefined {
        const cached = this.images.get(item);
        if (cached) return cached;
        const source = context.itemImage?.(item, 1, 0);
        if (!source) return undefined;
        const canvas = document.createElement("canvas");
        canvas.width = IMAGE_SIZE;
        canvas.height = IMAGE_SIZE;
        canvas.getContext("2d")!.drawImage(source, 0, 0, IMAGE_SIZE, IMAGE_SIZE);
        this.images.set(item, canvas);
        return canvas;
    }
}
