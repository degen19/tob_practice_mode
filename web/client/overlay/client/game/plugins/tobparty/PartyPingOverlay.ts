import { ClientState } from "../../ClientState";
import type { WidgetOverlay, WidgetOverlayDrawContext } from "../ClientPluginManager";
import type { PartyPlugin } from "./PartyPlugin";

type Point = [number, number];
type Shape = { points: Point[]; color: number; alpha: number };
type Rect = { x: number; y: number; w: number; h: number };

/** OverlayUtil.renderPolygon's fill: the colour at alpha 50. */
const FILL_ALPHA = 50 / 255;
const STROKE_WIDTH = 2;

/**
 * RuneLite's PartyPingOverlay: each ping's tile in the pinger's colour, its alpha 255 falling by one every 4 ms (gone
 * after about a second), with renderPolygon's 2px border and alpha-50 fill.
 */
export class PartyPingOverlay implements WidgetOverlay {
    readonly drawBelowWidgets = true;
    private shapes?: Shape[];

    constructor(private readonly plugin: PartyPlugin) {}

    signature(): string {
        this.shapes = this.build(performance.now());
        if (this.shapes.length === 0) return "";
        return JSON.stringify(this.shapes.map((s) => [s.points.map(([x, y]) => [Math.round(x), Math.round(y)]), s.color, s.alpha]));
    }

    draw(context: WidgetOverlayDrawContext): Rect[] {
        const shapes = this.shapes ?? this.build(performance.now());
        this.shapes = undefined;
        const glr = context.renderer as any;
        let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
        for (const s of shapes) {
            const rgb: [number, number, number] = [((s.color >> 16) & 0xff) / 255, ((s.color >> 8) & 0xff) / 255, (s.color & 0xff) / 255];
            glr.drawPolyline?.(s.points, STROKE_WIDTH, [...rgb, s.alpha / 255], true);
            glr.drawPolygon?.(s.points, [...rgb, FILL_ALPHA]);
            for (const [x, y] of s.points) {
                minX = Math.min(minX, x - STROKE_WIDTH); minY = Math.min(minY, y - STROKE_WIDTH);
                maxX = Math.max(maxX, x + STROKE_WIDTH); maxY = Math.max(maxY, y + STROKE_WIDTH);
            }
        }
        return Number.isFinite(minX) ? [{ x: minX, y: minY, w: maxX - minX, h: maxY - minY }] : [];
    }

    private build(now: number): Shape[] {
        const plugin = this.plugin;
        const pings = plugin.pendingPings;
        if (!plugin.isStarted() || pings.length === 0) return [];
        const scene = (plugin.getClient() as any).sceneGeometry;
        const out: Shape[] = [];
        for (let i = pings.length - 1; i >= 0; i--) {
            const ping = pings[i];
            const alpha = Math.max(0, 255 - Math.floor((now - ping.at) / 4));
            if (alpha <= 0) {
                pings.splice(i, 1);
                continue;
            }
            const sx = ping.x - (ClientState.baseX | 0), sy = ping.y - (ClientState.baseY | 0);
            if (!scene || sx < 0 || sy < 0 || sx >= 104 || sy >= 104) continue;
            const x = ping.x, y = ping.y;
            const points: Point[] = [];
            for (const [cx, cy] of [[x, y], [x + 1, y], [x + 1, y + 1], [x, y + 1]] as const) {
                const p = scene.worldToScreen(cx, scene.tileHeight(cx, cy, ping.plane, x + 0.5, y + 0.5), cy);
                if (!p) break;
                points.push([p[0], p[1]]);
            }
            if (points.length === 4) out.push({ points, color: ping.color, alpha });
        }
        return out;
    }
}
