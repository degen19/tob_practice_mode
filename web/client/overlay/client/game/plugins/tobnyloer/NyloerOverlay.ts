import { FONT_BOLD_12, FONT_PLAIN_12 } from "../../../ui/fonts";
import { drawTextGL } from "../../../widgets/components/TextRenderer";
import type { WidgetOverlay, WidgetOverlayDrawContext } from "../ClientPluginManager";
import { darkerTwice } from "./nyloer";
import type { Nyloer, NyloerPlugin } from "./NyloerPlugin";

type Rgba = [number, number, number, number];
type Point = [number, number];
type Label = { text: string; x: number; y: number; color: number; outline: number; font: number; scale: number };
type Tile = { points: Point[]; color: Rgba; width: number };
type Frame = { labels: Label[]; tiles: Tile[]; signature: string };

/** Nyloer's default size; a size scales the cache font from it. */
const BASE_FONT_SIZE = 12;
const OUTLINE_OFFSETS: Point[] = [[-1, -1], [-1, 1], [1, -1], [1, 1]];

/**
 * NyloerOverlay and NyloerTileOverlay: each living nylocas's label on its tile (stacked when they share one),
 * outlined on the diagonals as Nyloer draws it, and the role's tile highlights.
 */
function argbToRgba(argb: number): [number, number, number, number] {
    const v = argb >>> 0;
    return [((v >> 16) & 0xff) / 255, ((v >> 8) & 0xff) / 255, (v & 0xff) / 255, (v >>> 24 || 255) / 255];
}

export class NyloerOverlay implements WidgetOverlay {
    readonly drawBelowWidgets = true;
    private frame?: Frame;

    constructor(private readonly plugin: NyloerPlugin) {}

    signature(): string {
        this.frame = this.build();
        return this.frame.signature;
    }

    draw(context: WidgetOverlayDrawContext): { x: number; y: number; w: number; h: number }[] {
        const frame = this.frame ?? this.build();
        this.frame = undefined;
        const glr = context.renderer as any;
        let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
        const grow = (x: number, y: number) => {
            minX = Math.min(minX, x); minY = Math.min(minY, y);
            maxX = Math.max(maxX, x); maxY = Math.max(maxY, y);
        };
        for (const tile of frame.tiles) {
            glr.drawPolyline?.(tile.points, tile.width, tile.color, true);
            for (const [x, y] of tile.points) grow(x, y);
        }
        for (const l of frame.labels) {
            const font = context.fontLoader(l.font);
            const w = (font ? font.measure(l.text) : l.text.length * 7) * l.scale;
            const h = 16 * l.scale;
            const x = l.x - w / 2;
            const top = l.y - h + 3 * l.scale;
            const outlineAlpha = ((l.outline >>> 24) & 0xff) / 255;
            for (const [dx, dy] of OUTLINE_OFFSETS) {
                drawTextGL(context.renderer, context.fontLoader, l.text, x - 2 + dx, top + dy, w + 4, h, l.font,
                    l.outline & 0xffffff, 1, 2, false, outlineAlpha, undefined, l.scale, l.scale);
            }
            drawTextGL(context.renderer, context.fontLoader, l.text, x - 2, top, w + 4, h, l.font,
                l.color & 0xffffff, 1, 2, false, ((l.color >>> 24) & 0xff) / 255, undefined, l.scale, l.scale);
            grow(x - 2, top - 1);
            grow(x + w + 2, l.y + 4 * l.scale);
        }
        return Number.isFinite(minX) ? [{ x: minX, y: minY, w: maxX - minX, h: maxY - minY }] : [];
    }

    /** The plugin's font as a cache font: bold or plain 12, scaled to the size. */
    private font(nyloer: Nyloer): { font: number; scale: number } {
        const c = this.plugin.config;
        const bold = nyloer.isSplit ? c.splitFontsBold() === true : c.fontsBold() === true;
        const size = Number(nyloer.isSplit ? c.splitFontsSize() : c.fontsSize()) || BASE_FONT_SIZE;
        return { font: bold ? FONT_BOLD_12 : FONT_PLAIN_12, scale: size / BASE_FONT_SIZE };
    }

    private text(nyloer: Nyloer): string {
        const c = this.plugin.config;
        const prefix = String(nyloer.isSplit ? c.splitPrefix() : c.wavePrefix());
        if (c.showNylocasSymbol()) return prefix + nyloer.symbol;
        if (c.showNylocasWave()) return prefix + nyloer.waveSpawned;
        return prefix;
    }

    private build(): Frame {
        const frame: Frame = { labels: [], tiles: [], signature: "" };
        const plugin = this.plugin;
        const client: any = plugin.getClient();
        const geom = client.sceneGeometry;
        const ecs = client.npcEcs;
        if (!plugin.isStarted() || !geom || !ecs || plugin.nyloersIndexMap.size === 0) return frame;

        const stacks = new Map<string, number>();
        for (let i = plugin.nyloers.length - 1; i >= 0; i--) {
            const nyloer = plugin.nyloers[i];
            if (!nyloer.alive || plugin.isDying(nyloer.index) || !ecs.isActive(nyloer.ecsId)) continue;
            const state = ecs.getServerState(nyloer.ecsId);
            const key = state ? `${state.tileX},${state.tileY},${ecs.getLevel(nyloer.ecsId)}` : `e${nyloer.ecsId}`;
            const { font, scale } = this.font(nyloer);
            const offset = stacks.get(key) ?? 0;
            stacks.set(key, offset + 15 * scale);
            const cx = ecs.getWorldX(nyloer.ecsId) / 128, cy = ecs.getWorldY(nyloer.ecsId) / 128;
            const p = geom.worldToScreen(cx, geom.tileHeight(cx, cy, ecs.getLevel(nyloer.ecsId) | 0), cy);
            if (!p) continue;
            const color = plugin.shouldDim(nyloer) ? darkerTwice(nyloer.color) : nyloer.color;
            frame.labels.push({ text: this.text(nyloer), x: p[0], y: p[1] + offset, color, outline: nyloer.outlineColor, font, scale });
        }

        const width = Math.max(0, Number(plugin.config.tileHighlightWidth()) || 0);
        for (const nyloer of plugin.nyloersIndexMap.values()) {
            if (!nyloer.alive || plugin.isDying(nyloer.index) || !ecs.isActive(nyloer.ecsId)) continue;
            const show = (nyloer.type === "mage" && plugin.renderMage) || (nyloer.type === "range" && plugin.renderRange)
                || (nyloer.type === "melee" && plugin.renderMelee);
            if (!show) continue;
            const trueTile = nyloer.type === "mage" ? plugin.config.displayMageTilesAsTrueTiles()
                : nyloer.type === "range" ? plugin.config.displayRangeTilesAsTrueTiles() : plugin.config.displayMeleeTilesAsTrueTiles();
            const size = Math.max(1, ecs.getSize(nyloer.ecsId) | 0);
            const plane = ecs.getLevel(nyloer.ecsId) | 0;
            let x0: number, y0: number;
            if (trueTile) {
                const state = ecs.getServerState(nyloer.ecsId);
                if (!state) continue;
                x0 = state.tileX; y0 = state.tileY;
            } else {
                x0 = ecs.getWorldX(nyloer.ecsId) / 128 - size / 2;
                y0 = ecs.getWorldY(nyloer.ecsId) / 128 - size / 2;
            }
            const corners: Point[] = [[x0, y0], [x0 + size, y0], [x0 + size, y0 + size], [x0, y0 + size]];
            const points: Point[] = [];
            for (const [x, y] of corners) {
                const p = geom.worldToScreen(x, geom.tileHeight(x, y, plane, x0 + size / 2, y0 + size / 2), y);
                if (!p) break;
                points.push([p[0], p[1]]);
            }
            if (points.length === 4) frame.tiles.push({ points, color: argbToRgba(nyloer.color), width });
        }

        if (frame.labels.length + frame.tiles.length > 0) {
            frame.signature = JSON.stringify([
                frame.labels.map((l) => [l.text, Math.round(l.x), Math.round(l.y), l.color, l.outline, l.font, l.scale]),
                frame.tiles.map((t) => [t.points.map(([x, y]) => [Math.round(x), Math.round(y)]), t.color, t.width]),
            ]);
        }
        return frame;
    }
}
