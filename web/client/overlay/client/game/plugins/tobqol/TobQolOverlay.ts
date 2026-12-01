import { FONT_BOLD_12, FONT_PLAIN_11, FONT_PLAIN_12 } from "../../../ui/fonts";
import { drawTextGL } from "../../../widgets/components/TextRenderer";
import type { WidgetOverlay, WidgetOverlayDrawContext } from "../ClientPluginManager";
import { localPlayerIndex } from "../tobplugins/tob";
import type { TobQolPlugin } from "./TobQolPlugin";

type Text = { text: string; x: number; y: number; color: number; font: number; scale: number };

const PLAYER_LOGICAL_HEIGHT = 200;
const RED = 0xff0000;
const GREEN = 0x00ff00;
const WHITE = 0xffffff;
const RS_FONT_SIZE = 16;

/** ToB QoL's scene overlays: the instance timer over your head (and Xarpus), and the red crabs' health. */
export class TobQolOverlay implements WidgetOverlay {
    readonly drawBelowWidgets = true;
    private texts?: Text[];

    constructor(private readonly plugin: TobQolPlugin) {}

    signature(): string {
        this.texts = this.build();
        if (this.texts.length === 0) return "";
        return JSON.stringify(this.texts.map((t) => [t.text, Math.round(t.x), Math.round(t.y), t.color, t.font, t.scale]));
    }

    draw(context: WidgetOverlayDrawContext): { x: number; y: number; w: number; h: number }[] {
        const texts = this.texts ?? this.build();
        this.texts = undefined;
        let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
        for (const t of texts) {
            const font = context.fontLoader(t.font);
            const w = (font ? font.measure(t.text) : t.text.length * 7) * t.scale;
            const h = RS_FONT_SIZE * t.scale;
            const x = t.x - w / 2;
            drawTextGL(context.renderer, context.fontLoader, t.text, x - 2, t.y - h + 3 * t.scale, w + 4, h, t.font,
                t.color & 0xffffff, 1, 2, true, 1, undefined, t.scale, t.scale);
            minX = Math.min(minX, x); minY = Math.min(minY, t.y - h);
            maxX = Math.max(maxX, x + w); maxY = Math.max(maxY, t.y + 4 * t.scale);
        }
        return Number.isFinite(minX) ? [{ x: minX, y: minY, w: maxX - minX, h: maxY - minY }] : [];
    }

    /** The plugin font as a cache font: RS fonts at 16, other families as RS Regular (or Bold) at `size`. */
    private font(size: number): { font: number; scale: number } {
        const config = this.plugin.config;
        const type = String(config.fontType());
        if (type === "BOLD") return { font: FONT_BOLD_12, scale: size / RS_FONT_SIZE };
        if (type === "SMALL") return { font: FONT_PLAIN_11, scale: size / RS_FONT_SIZE };
        if (type === "REGULAR") return { font: FONT_PLAIN_12, scale: size / RS_FONT_SIZE };
        const style = String(config.fontStyle());
        const bold = style === "BOLD" || style === "BOLD_ITALICIZED";
        return { font: bold ? FONT_BOLD_12 : FONT_PLAIN_12, scale: size / RS_FONT_SIZE };
    }

    private pluginFontSize(): number {
        const type = String(this.plugin.config.fontType());
        return type === "REGULAR" || type === "BOLD" || type === "SMALL" ? RS_FONT_SIZE : Number(this.plugin.config.fontSize()) || RS_FONT_SIZE;
    }

    private build(): Text[] {
        const plugin = this.plugin;
        const client: any = plugin.getClient();
        const geom = client.sceneGeometry;
        if (!plugin.isStarted() || !geom || plugin.region === undefined) return [];
        const out: Text[] = [];
        const at = (x: number, y: number, plane: number, zOffset: number) =>
            geom.worldToScreen(x, geom.tileHeight(x, y, plane) - zOffset / 128, y);

        if (plugin.showInstanceTimer()) {
            const text = String(plugin.tickCycle);
            const color = plugin.tickCycle > 0 ? RED : GREEN;
            const { font, scale } = this.font(Number(plugin.config.instanceTimerSize()) || RS_FONT_SIZE);
            const index = localPlayerIndex(client);
            if (index !== undefined) {
                const players = client.playerEcs;
                const z = PLAYER_LOGICAL_HEIGHT + 60 + (Number(plugin.config.instanceTimerOffset()) | 0) * 10;
                const p = at(players.getX(index) / 128, players.getY(index) / 128, players.getLevel(index) | 0, z);
                if (p) out.push({ text, x: p[0], y: p[1], color, font, scale });
            }
            const xarpus = plugin.xarpusNpc();
            if (xarpus !== undefined && plugin.config.xarpusInstanceTimer()) {
                const npcs = client.npcEcs;
                const p = at(npcs.getWorldX(xarpus) / 128, npcs.getWorldY(xarpus) / 128, npcs.getLevel(xarpus) | 0, 50);
                if (p) out.push({ text, x: p[0], y: p[1], color, font, scale });
            }
        }

        const { font, scale } = this.font(this.pluginFontSize());
        const lineHeight = RS_FONT_SIZE * scale;
        const npcs = client.npcEcs;
        const hpType = String(plugin.config.maidenCrabHPDisplayType());
        if (hpType !== "OFF" && plugin.crabs.size > 0) {
            const stacked = new Map<string, number>();
            for (const crab of plugin.crabs.values()) {
                if (crab.current <= 0 || !npcs.isActive(crab.ecsId)) continue;
                const pieces = [hpType === "PERCENT" ? truncatedPercent(crab.current, crab.base) : String(crab.current)];
                if (plugin.config.maidenCrabProcDisplay()) pieces.push(crab.phaseKey);
                const state = npcs.getServerState(crab.ecsId);
                const key = state ? `${state.tileX},${state.tileY}` : `e${crab.ecsId}`;
                const offset = stacked.get(key) ?? 0;
                stacked.set(key, offset + lineHeight);
                const p = at(npcs.getWorldX(crab.ecsId) / 128, npcs.getWorldY(crab.ecsId) / 128, npcs.getLevel(crab.ecsId) | 0, 0);
                if (p) out.push({ text: pieces.join(" | "), x: p[0], y: p[1] - offset, color: plugin.crabColor(crab), font, scale });
            }
        }

        if (plugin.config.verzikReds()) {
            for (const red of plugin.reds.values()) {
                if (red.dead || !npcs.isActive(red.ecsId)) continue;
                const text = (red.ratio > 0 && red.scale > 0 ? (red.ratio / red.scale) * 100 : 100).toFixed(1);
                const p = at(npcs.getWorldX(red.ecsId) / 128, npcs.getWorldY(red.ecsId) / 128, npcs.getLevel(red.ecsId) | 0, 80);
                if (p) out.push({ text, x: p[0], y: p[1], color: WHITE, font, scale });
            }
        }
        return out;
    }
}

/** Health.truncatedPercent: the percentage to one decimal, as Java's Double.toString prints it. */
function truncatedPercent(current: number, base: number): string {
    return base > 0 ? (Math.round((current / base) * 1000) / 10).toFixed(1) : "0.0";
}
