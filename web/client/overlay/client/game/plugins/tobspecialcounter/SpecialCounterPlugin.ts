import { Color } from "@runelite/awt/Color";
import type { GameStateChanged, NpcDespawned } from "@runelite/api/events";
import { GameState } from "@runelite/api/GameState";
import { ConfigManager } from "@runelite/client/config/ConfigManager";
import { Plugin, type PluginDescriptor } from "@runelite/client/plugins/Plugin";
import { CLIENT_TOKEN, inject } from "@runelite/client/plugins/PluginInjector";
import { Notifier } from "@runelite/client/Notifier";
import { TooltipManager } from "@runelite/client/ui/overlay/tooltip/TooltipManager";
import type { OsrsClient } from "../../OsrsClient";
import type { WidgetOverlay } from "../ClientPluginManager";
import { type InfoBox, InfoBoxRow } from "../tobplugins/InfoBoxRow";
import { PARTY_SPEC_TARGET_VARPS, PARTY_SPEC_VARPS, RoomAttemptWatch, decodePartySpec, decodeSpecTarget } from "../tobplugins/serverData";
import { localPlayerIndex } from "../tobplugins/tob";
import { SpecDropOverlay } from "./SpecDropOverlay";
import { SpecialCounterConfig } from "./SpecialCounterConfig";
import { SPECIAL_WEAPONS, SpecCounters, thresholdMessage, thresholdReached } from "./specialWeapons";

export type SpecDrop = { serverIndex: number; text: string; item: number; at: number };

/**
 * RuneLite's Special Attack Counter, fed by the server for the whole raid (no party plugin): every raider's (and
 * bot's) special attacks with a counter weapon, counted per weapon in an infobox (with each raider's share in its
 * tooltip), the defence drain infobox, threshold notifications, and a spec drop rising over whoever specced (misses
 * too, if set).
 */
export class SpecialCounterPlugin extends Plugin {
    static descriptor: PluginDescriptor = {
        name: "Special Attack Counter",
        description: "Track special attacks used on NPCs",
        tags: ["combat", "npcs", "overlay", "tob", "party", "spec"],
        enabledByDefault: true,
        configKey: "specialcounterplugin",
    };

    static config = SpecialCounterConfig;
    readonly config = inject(ConfigManager).getConfig(SpecialCounterConfig);
    private readonly osrsClient: OsrsClient;
    private readonly tooltips = inject(TooltipManager);
    readonly counters = new SpecCounters();
    private readonly attempts = new RoomAttemptWatch();
    readonly drops: SpecDrop[] = [];
    private readonly lastValues = new Map<number, number>();
    private readonly overlays: WidgetOverlay[];
    private readonly infoBoxes: InfoBoxRow;
    private readonly notifier: { notify(message: string): void };

    constructor(osrsClient?: OsrsClient, notifier?: { notify(message: string): void }) {
        super();
        this.osrsClient = osrsClient ?? inject<OsrsClient>(CLIENT_TOKEN);
        this.notifier = notifier ?? new Notifier(this.osrsClient as any);
        this.infoBoxes = new InfoBoxRow("SpecialCounterInfoBoxes", () => this.boxes(), () => this.mouse());
        this.overlays = [this.infoBoxes, new SpecDropOverlay(this)];
    }

    getClient(): OsrsClient {
        return this.osrsClient;
    }

    widgetOverlays(): WidgetOverlay[] {
        return this.overlays;
    }

    protected async startUp(): Promise<void> {
        this.tooltips.add(this.infoBoxes.tooltipSource);
        this.reset();
        for (const id of PARTY_SPEC_VARPS) this.lastValues.set(id, this.varp(id));
    }

    protected async shutDown(): Promise<void> {
        this.tooltips.remove(this.infoBoxes.tooltipSource);
        this.reset();
    }

    private reset(): void {
        this.counters.clear();
        this.drops.length = 0;
        this.lastValues.clear();
    }

    private varp(id: number): number {
        return (this.osrsClient as any).varManager?.getVarp?.(id) | 0;
    }

    private mouse(): { x: number; y: number } | undefined {
        const input: any = (this.osrsClient as any).inputManager;
        const x = Number(input?.mouseX), y = Number(input?.mouseY);
        return Number.isFinite(x) && Number.isFinite(y) ? { x, y } : undefined;
    }

    onGameStateChanged(event: GameStateChanged): void {
        const state = event.getGameState();
        if (state === GameState.LOGIN_SCREEN || state === GameState.HOPPING) this.reset();
    }

    onNpcDespawned(event: NpcDespawned): void {
        const npc: any = event.getNpc();
        if (npc.isDead?.() !== false) this.counters.npcDied(npc.index);
    }

    onGameTick(): void {
        if (this.attempts.changed(this.osrsClient)) {
            this.counters.clear();
            this.drops.length = 0;
        }
        this.readSpecs(performance.now());
    }

    /** Takes every spec varp that changed since it was last read (what it held when first read is a baseline). */
    readSpecs(now: number): void {
        const changed: { serial: number; index: number; damage: number; weapon: number; target: number }[] = [];
        PARTY_SPEC_VARPS.forEach((id, i) => {
            const value = this.varp(id);
            const last = this.lastValues.get(id);
            this.lastValues.set(id, value);
            if (last === undefined || last === value) return;
            const spec = decodePartySpec(value);
            if (!spec) return;
            const target = decodeSpecTarget(this.varp(PARTY_SPEC_TARGET_VARPS[i]), spec.serial);
            if (target !== undefined) changed.push({ ...spec, target });
        });
        changed.sort((a, b) => a.serial - b.serial);
        for (const s of changed) {
            const weapon = SPECIAL_WEAPONS[s.weapon];
            if (!weapon) continue;
            const counter = this.counters.add(s.weapon, s.damage, s.target, this.who(s.index));
            if (counter && this.config.infobox() === true && this.config.thresholdNotification() === true
                && thresholdReached(this.threshold(s.weapon), counter.count)) {
                this.notifier.notify(thresholdMessage(weapon));
            }
            const drop = s.damage > 0 ? this.config.specDrops() === true : this.config.specDropMisses() === true;
            if (drop) this.drops.push({ serverIndex: s.index, text: String(s.damage), item: weapon.items[0], at: now });
        }
    }

    /** "You" for yourself (SpecialCounter's tooltip), else the raider's name. */
    private who(serverIndex: number): string {
        const players: any = (this.osrsClient as any).playerEcs;
        const local = localPlayerIndex(this.osrsClient as any);
        const index = players?.getIndexForServerId?.(serverIndex);
        if (index !== undefined && index === local) return "You";
        return (index !== undefined ? players.getName(index) : undefined) ?? `Player ${serverIndex}`;
    }

    private threshold(weapon: number): number {
        const key = SPECIAL_WEAPONS[weapon]?.threshold;
        return key ? Number((this.config as any)[key]?.()) | 0 : 0;
    }

    /** The counters in the order they were made, the defence drain box just before the first draining weapon's. */
    private boxes(): InfoBox[] {
        if (this.config.infobox() !== true) return [];
        const out: InfoBox[] = [];
        const drainWeapon = this.config.defenceDrainInfobox() === true ? this.counters.drainWeapon : undefined;
        for (const c of this.counters.counters.values()) {
            const weapon = SPECIAL_WEAPONS[c.weapon];
            if (c.weapon === drainWeapon) {
                const text = this.counters.drainText();
                out.push({ image: weapon.items[0], text, color: Color.WHITE, tooltip: `Opponent defence has been reduced by ${text}.` });
            }
            const threshold = this.threshold(c.weapon);
            const color = threshold > 0 ? (c.count >= threshold ? Color.GREEN : Color.RED) : Color.WHITE;
            out.push({ image: weapon.items[0], text: String(c.count), color, tooltip: this.counters.tooltip(c) });
        }
        return out;
    }
}
