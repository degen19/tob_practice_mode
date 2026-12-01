import { GLGraphics2D } from "@runelite/client/ui/overlay/GLGraphics2D";
import type { WidgetOverlay, WidgetOverlayDrawContext } from "../ClientPluginManager";
import type { PredictedHitsPlugin } from "./PredictedHitsPlugin";

const PLAYER_LOGICAL_HEIGHT = 200;
/** The last part of its time a number fades over. */
const FADE_PART = 0.4;
const FADE_STEPS = 10;
const CACHE_MAX = 400;

type Placed = { text: string; x: number; y: number; alpha: number };

/** The numbers over raiders' heads: Arial, drawn once per text/size/colour/fade step onto a small canvas. */
export class PredictedHitsOverlay implements WidgetOverlay {
    readonly drawBelowWidgets = true;
    private placed?: Placed[];
    private readonly canvases = new Map<string, HTMLCanvasElement>();

    constructor(private readonly plugin: PredictedHitsPlugin) {}

    signature(): string {
        this.placed = this.build(performance.now());
        if (this.placed.length === 0) return "";
        return JSON.stringify(this.placed.map((p) => [p.text, Math.round(p.x), Math.round(p.y), p.alpha]));
    }

    draw(context: WidgetOverlayDrawContext): { x: number; y: number; w: number; h: number }[] {
        const placed = this.placed ?? this.build(performance.now());
        this.placed = undefined;
        if (placed.length === 0) return [];
        const g = new GLGraphics2D(context, { x: 0, y: 0, scaleX: 1, scaleY: 1 });
        const out: { x: number; y: number; w: number; h: number }[] = [];
        for (const p of placed) {
            const canvas = this.canvas(p.text, p.alpha);
            if (!canvas) continue;
            const x = Math.round(p.x - canvas.width / 2), y = Math.round(p.y - canvas.height);
            g.drawImage(canvas, x, y);
            out.push({ x, y, w: canvas.width, h: canvas.height });
        }
        return out;
    }

    private build(now: number): Placed[] {
        const plugin = this.plugin;
        if (!plugin.isStarted() || plugin.shown.size === 0) return [];
        const client: any = plugin.getClient();
        const geom = client.sceneGeometry;
        const players = client.playerEcs;
        if (!geom || !players) return [];
        const duration = Math.max(100, Number(plugin.config.duration()) || 1800);
        const offset = Number(plugin.config.heightOffset()) | 0;
        const out: Placed[] = [];
        for (const [serverIndex, hit] of plugin.shown) {
            const age = now - hit.at;
            if (age >= duration) {
                plugin.shown.delete(serverIndex);
                continue;
            }
            const index = players.getIndexForServerId(serverIndex);
            if (index === undefined) continue;
            const x = players.getX(index) / 128, y = players.getY(index) / 128, plane = players.getLevel(index) | 0;
            const p = geom.worldToScreen(x, geom.tileHeight(x, y, plane) - PLAYER_LOGICAL_HEIGHT / 128, y);
            if (!p) continue;
            const fadeFrom = duration * (1 - FADE_PART);
            const alpha = age <= fadeFrom ? 1 : Math.max(0, 1 - (age - fadeFrom) / (duration - fadeFrom));
            out.push({ text: String(hit.damage), x: p[0], y: p[1] - offset, alpha: Math.round(alpha * FADE_STEPS) / FADE_STEPS });
        }
        return out;
    }

    /** The number in Arial with a black shadow, at this alpha. */
    private canvas(text: string, alpha: number): HTMLCanvasElement | undefined {
        if (alpha <= 0) return undefined;
        const size = Number(this.plugin.config.fontSize()) || 18;
        const argb = Number(this.plugin.config.textColor()) >>> 0;
        const key = `${text}|${size}|${argb}|${alpha}`;
        let canvas = this.canvases.get(key);
        if (canvas) return canvas;
        if (this.canvases.size > CACHE_MAX) this.canvases.clear();
        canvas = document.createElement("canvas");
        const font = `${size}px Arial, "Liberation Sans", Helvetica, sans-serif`;
        const measure = canvas.getContext("2d")!;
        measure.font = font;
        canvas.width = Math.ceil(measure.measureText(text).width) + 2;
        canvas.height = Math.ceil(size * 1.25) + 1;
        const ctx = canvas.getContext("2d")!;
        ctx.font = font;
        ctx.textBaseline = "alphabetic";
        const baseline = Math.round(size);
        const a = (((argb >>> 24) & 0xff) / 255 || 1) * alpha;
        ctx.globalAlpha = a;
        ctx.fillStyle = "#000";
        ctx.fillText(text, 1, baseline + 1);
        ctx.fillStyle = `rgb(${(argb >>> 16) & 0xff},${(argb >>> 8) & 0xff},${argb & 0xff})`;
        ctx.fillText(text, 0, baseline);
        this.canvases.set(key, canvas);
        return canvas;
    }
}
