import type { GameStateChanged, NpcDespawned } from "@runelite/api/events";
import { GameState } from "@runelite/api/GameState";
import {
    TOB_NYLOCAS_DEATH_MAGIC_DETONATE, TOB_NYLOCAS_DEATH_MAGIC_STANDARD, TOB_NYLOCAS_DEATH_MELEE_DETONATE,
    TOB_NYLOCAS_DEATH_MELEE_STANDARD, TOB_NYLOCAS_DEATH_RANGED_DETONATE, TOB_NYLOCAS_DEATH_RANGED_STANDARD,
} from "@runelite/api/gameval/SpotanimID";
import { Plugin, type PluginDescriptor } from "@runelite/client/plugins/Plugin";
import { CLIENT_TOKEN, inject } from "@runelite/client/plugins/PluginInjector";
import { MenuTargetType } from "../../../rs/MenuEntry";
import type { SimpleMenuEntry } from "../../../ui/menu/MenuEngine";
import type { MenuTransformContext } from "../../../ui/menu/menuTransforms";
import type { OsrsClient } from "../../OsrsClient";
import { DOOMED_NYLOS, NYLO_DOOM_VARPS, RoomAttemptWatch, decodeNyloDoom } from "../tobplugins/serverData";

const NYLO_DEATH_SPOTANIMS = new Set([
    TOB_NYLOCAS_DEATH_MELEE_STANDARD, TOB_NYLOCAS_DEATH_MELEE_DETONATE, TOB_NYLOCAS_DEATH_RANGED_STANDARD,
    TOB_NYLOCAS_DEATH_RANGED_DETONATE, TOB_NYLOCAS_DEATH_MAGIC_STANDARD, TOB_NYLOCAS_DEATH_MAGIC_DETONATE,
]);

/**
 * Nylo Death Indicators (InfernoStats/Nylo-Death-Indicators), fed by the server: when any raider throws an attack
 * that kills a nylocas, it stops being drawn and clicked on this screen (its hitsplats and health bar too), and the
 * nylocas death graphics are hidden. Only on the client: the NPC stays in the game, so nobody's facing changes.
 */
export class NyloDeathIndicatorsPlugin extends Plugin {
    static descriptor: PluginDescriptor = {
        name: "Nylo Death Indicators",
        description: "Hide dead nylos faster",
        tags: ["tob", "nylo", "nylocas", "theatre", "death", "hide"],
        enabledByDefault: true,
        configKey: "nylodeathindicatorsplugin",
    };

    private readonly osrsClient: OsrsClient;
    /** NPC indices of the doomed nylocas. */
    readonly doomed = DOOMED_NYLOS;
    private readonly attempts = new RoomAttemptWatch();
    private readonly lastValues = new Map<number, number>();

    constructor(osrsClient?: OsrsClient) {
        super();
        this.osrsClient = osrsClient ?? inject<OsrsClient>(CLIENT_TOKEN);
    }

    protected async startUp(): Promise<void> {
        this.doomed.clear();
        this.snapshot();
    }

    protected async shutDown(): Promise<void> {
        this.doomed.clear();
        this.lastValues.clear();
    }

    private varp(id: number): number {
        return (this.osrsClient as any).varManager?.getVarp?.(id) | 0;
    }

    /** What the varps already hold counts as seen: only a change dooms or reveals. */
    private snapshot(): void {
        for (const id of NYLO_DOOM_VARPS) this.lastValues.set(id, this.varp(id));
    }

    onGameStateChanged(event: GameStateChanged): void {
        const state = event.getGameState();
        if (state === GameState.LOGIN_SCREEN || state === GameState.HOPPING) {
            this.doomed.clear();
            this.lastValues.clear();
        }
    }

    onGameTick(): void {
        if (this.attempts.changed(this.osrsClient)) this.doomed.clear();
        this.readDooms();
    }

    /** Applies every doom varp that changed since it was last read, oldest serial first. */
    readDooms(): void {
        const changed: { serial: number; index: number; revealed: boolean }[] = [];
        for (const id of NYLO_DOOM_VARPS) {
            const value = this.varp(id);
            const last = this.lastValues.get(id);
            this.lastValues.set(id, value);
            if (last === undefined || last === value) continue;
            const doom = decodeNyloDoom(value);
            if (doom) changed.push(doom);
        }
        changed.sort((a, b) => a.serial - b.serial);
        for (const doom of changed) {
            if (doom.revealed) this.doomed.delete(doom.index);
            else this.doomed.add(doom.index);
        }
    }

    onNpcDespawned(event: NpcDespawned): void {
        this.doomed.delete(event.getNpc().index);
    }

    shouldDrawNpc(ecsId: number): boolean {
        if (this.doomed.size === 0 || !this.isStarted()) return true;
        return !this.doomed.has(((this.osrsClient as any).npcEcs?.getServerId?.(ecsId) | 0));
    }

    shouldDrawWorldSpot(spotId: number): boolean {
        return !this.isStarted() || !NYLO_DEATH_SPOTANIMS.has(spotId);
    }

    /** A doomed nylocas is dead to the client (RuneLite's NPC.setDead): none of its options. */
    transformMenuEntries(entries: SimpleMenuEntry[], _context: MenuTransformContext): SimpleMenuEntry[] {
        if (this.doomed.size === 0 || !this.isStarted()) return entries;
        const kept = entries.filter((e) => !(e.targetType === MenuTargetType.NPC && typeof e.npcServerId === "number" && this.doomed.has(e.npcServerId)));
        return kept.length === entries.length ? entries : kept;
    }
}
