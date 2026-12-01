import type { WidgetOverlay, WidgetOverlayDrawContext } from "../ClientPluginManager";
import type { PartyPlugin } from "./PartyPlugin";

const PLAYER_LOGICAL_HEIGHT = 200;
/** SpriteID.SPELL_VENGEANCE_OTHER, as PartyStatusOverlay draws it. */
const VENGEANCE_SPRITE = 561;

type Placed = { x: number; y: number };

/** The vengeance icon centred on each raider at half their height (Player.getCanvasImageLocation). */
export class PartyStatusOverlay implements WidgetOverlay {
    readonly drawBelowWidgets = true;
    private placed?: Placed[];

    constructor(private readonly plugin: PartyPlugin) {}

    signature(): string {
        this.placed = this.build();
        if (this.placed.length === 0) return "";
        return JSON.stringify(this.placed.map((p) => [Math.round(p.x), Math.round(p.y)]));
    }

    private build(): Placed[] {
        const plugin = this.plugin;
        if (!plugin.isStarted() || plugin.vengeance.size === 0 || plugin.config.statusOverlayVeng() !== true) return [];
        const client: any = plugin.getClient();
        const geom = client.sceneGeometry;
        const players = client.playerEcs;
        if (!geom || !players) return [];
        const own = plugin.config.statusOverlayRenderSelf() === true ? undefined : plugin.ownServerIndex();
        const out: Placed[] = [];
        for (const serverIndex of plugin.vengeance) {
            if (serverIndex === own) continue;
            const index = players.getIndexForServerId(serverIndex);
            if (index === undefined) continue;
            const x = players.getX(index) / 128, y = players.getY(index) / 128, plane = players.getLevel(index) | 0;
            const p = geom.worldToScreen(x, geom.tileHeight(x, y, plane) - PLAYER_LOGICAL_HEIGHT / 2 / 128, y);
            if (p) out.push({ x: p[0], y: p[1] });
        }
        return out;
    }

    draw(context: WidgetOverlayDrawContext): { x: number; y: number; w: number; h: number }[] {
        const placed = this.placed ?? this.build();
        this.placed = undefined;
        const sprite = context.sprite(VENGEANCE_SPRITE);
        if (!sprite) return [];
        const out: { x: number; y: number; w: number; h: number }[] = [];
        for (const p of placed) {
            const x = Math.round(p.x - sprite.w / 2), y = Math.round(p.y - sprite.h / 2);
            context.renderer.drawTexture(sprite, x, y, sprite.w, sprite.h);
            out.push({ x, y, w: sprite.w, h: sprite.h });
        }
        return out;
    }
}
