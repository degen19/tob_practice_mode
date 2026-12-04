import type { GameStateChanged } from "@runelite/api/events";
import { GameState } from "@runelite/api/GameState";
import { ConfigManager } from "@runelite/client/config/ConfigManager";
import { Plugin, type PluginDescriptor } from "@runelite/client/plugins/Plugin";
import { CLIENT_TOKEN, inject } from "@runelite/client/plugins/PluginInjector";
import type { OsrsClient } from "../../OsrsClient";
import type { WidgetOverlay } from "../ClientPluginManager";
import { localPlayerIndex } from "../tobplugins/tob";
import { PARTY_HIT_VARPS, decodePartyHit } from "../tobplugins/serverData";
import { PredictedHitsConfig } from "./PredictedHitsConfig";
import { PredictedHitsOverlay } from "./PredictedHitsOverlay";

export type ShownHit = { index: number; damage: number; at: number };

/**
 * Predicted Hits, fed by the server: the damage each raider (or bot) throws on a tick, all their hits together,
 * appears over their head for everyone in the room as their XP drop comes, before it lands, and fades.
 */
export class PredictedHitsPlugin extends Plugin {
    static descriptor: PluginDescriptor = {
        name: "Predicted Hits",
        description: "Show each raider's thrown damage over their head",
        tags: ["tob", "theatre", "party", "predicted", "hit", "damage", "xp drop"],
        enabledByDefault: true,
        configKey: "tobpredictedhitsplugin",
    };

    static config = PredictedHitsConfig;
    readonly config = inject(ConfigManager).getConfig(PredictedHitsConfig);
    readonly widgetOverlay: WidgetOverlay;
    private readonly osrsClient: OsrsClient;
    /** The latest hit of each player (server index). */
    readonly shown = new Map<number, ShownHit>();
    private readonly lastValues = new Map<number, number>();

    constructor(osrsClient?: OsrsClient) {
        super();
        this.osrsClient = osrsClient ?? inject<OsrsClient>(CLIENT_TOKEN);
        this.widgetOverlay = new PredictedHitsOverlay(this);
    }

    getClient(): OsrsClient {
        return this.osrsClient;
    }

    protected async startUp(): Promise<void> {
        this.shown.clear();
        this.baseline();
    }

    protected async shutDown(): Promise<void> {
        this.shown.clear();
        this.lastValues.clear();
    }

    private varp(id: number): number {
        return (this.osrsClient as any).varManager?.getVarp?.(id) | 0;
    }

    private baseline(): void {
        for (const id of PARTY_HIT_VARPS) this.lastValues.set(id, this.varp(id));
    }

    onGameStateChanged(event: GameStateChanged): void {
        const state = event.getGameState();
        if (state === GameState.LOGIN_SCREEN || state === GameState.HOPPING) {
            this.shown.clear();
            this.lastValues.clear();
        }
    }

    onGameTick(): void {
        this.readHits(performance.now());
    }

    /** Takes every hit varp that changed since it was last read (what it held when first read is a baseline). */
    readHits(now: number): void {
        const changed: { serial: number; index: number; damage: number }[] = [];
        for (const id of PARTY_HIT_VARPS) {
            const value = this.varp(id);
            const last = this.lastValues.get(id);
            this.lastValues.set(id, value);
            if (last === undefined || last === value) continue;
            const hit = decodePartyHit(value);
            if (hit) changed.push(hit);
        }
        changed.sort((a, b) => a.serial - b.serial);
        const own = this.ownServerIndex();
        for (const hit of changed) {
            if (hit.index === own && this.config.showOwn() !== true) continue;
            this.shown.set(hit.index, { index: hit.index, damage: hit.damage, at: now });
        }
    }

    private ownServerIndex(): number | undefined {
        const local = localPlayerIndex(this.osrsClient as any);
        return local === undefined ? undefined : (this.osrsClient as any).playerEcs?.getServerIdForIndex?.(local);
    }
}
