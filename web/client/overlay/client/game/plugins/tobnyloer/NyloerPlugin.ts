import type { ChatMessage, ConfigChanged, GameStateChanged, NpcChanged, NpcDespawned, NpcSpawned } from "@runelite/api/events";
import { GameState } from "@runelite/api/GameState";
import {
    NYLOCAS_BOSS_MAGIC, NYLOCAS_BOSS_MAGIC_HARD, NYLOCAS_BOSS_MAGIC_STORY, NYLOCAS_BOSS_MELEE, NYLOCAS_BOSS_MELEE_HARD,
    NYLOCAS_BOSS_MELEE_STORY, NYLOCAS_BOSS_RANGED, NYLOCAS_BOSS_RANGED_HARD, NYLOCAS_BOSS_RANGED_STORY, NYLOCAS_BOSS_SPAWNING,
    NYLOCAS_BOSS_SPAWNING_HARD, NYLOCAS_BOSS_SPAWNING_STORY, TOB_NYLOCAS_SUPPORT, TOB_NYLOCAS_SUPPORT_HARD, TOB_NYLOCAS_SUPPORT_STORY,
} from "@runelite/api/gameval/NpcID";
import { ConfigManager } from "@runelite/client/config/ConfigManager";
import { Keybind } from "@runelite/client/config/Keybind";
import { Plugin, type PluginDescriptor } from "@runelite/client/plugins/Plugin";
import { CLIENT_TOKEN, inject } from "@runelite/client/plugins/PluginInjector";
import { ClientToolbar } from "@runelite/client/ui/ClientToolbar";
import type { NavigationButton } from "@runelite/client/ui/NavigationButton";
import { getCurrentTick } from "../../../network/serverConnection/timing";
import { toRuneLiteGameState } from "../../../runelite/impl/GameStateMapping";
import { MenuTargetType } from "../../../rs/MenuEntry";
import type { SimpleMenuEntry } from "../../../ui/menu/MenuEngine";
import type { MenuTransformContext } from "../../../ui/menu/menuTransforms";
import { ClientState } from "../../ClientState";
import type { OsrsClient } from "../../OsrsClient";
import type { HealthBarEvent, WidgetOverlay } from "../ClientPluginManager";
import { TobRegion, currentTobRegion, npcName, realTile } from "../tobplugins/tob";
import { DOOMED_NYLOS } from "../tobplugins/serverData";
import { NyloerConfig } from "./NyloerConfig";
import { NyloerOverlay } from "./NyloerOverlay";
import { createNyloerNavigationButton } from "./NyloerPanel";
import {
    darkerPresetEntries, entryToSwap, loadSwaps, nyloTypeOf, parseDarkerEntries, parseDarkerPresets, parseFontColors, spawnName,
    ticksToTime, type CustomSwap, type NyloSize, type NyloType,
} from "./nyloer";

const PILLARS = new Set([TOB_NYLOCAS_SUPPORT, TOB_NYLOCAS_SUPPORT_STORY, TOB_NYLOCAS_SUPPORT_HARD]);
const BOSS_SPAWNS = new Set([NYLOCAS_BOSS_SPAWNING, NYLOCAS_BOSS_SPAWNING_STORY, NYLOCAS_BOSS_SPAWNING_HARD]);
/** StatsHandler.isNylocasVasiliasDespawn, as Nyloer lists it (story and hard by their spawning forms). */
const BOSS_DESPAWNS = new Set([NYLOCAS_BOSS_MELEE, NYLOCAS_BOSS_MAGIC, NYLOCAS_BOSS_RANGED, NYLOCAS_BOSS_SPAWNING_STORY, NYLOCAS_BOSS_SPAWNING_HARD]);
const BOSS_ROTATION = new Map<number, number>([
    [NYLOCAS_BOSS_MELEE, 0], [NYLOCAS_BOSS_MELEE_STORY, 0], [NYLOCAS_BOSS_MELEE_HARD, 0],
    [NYLOCAS_BOSS_MAGIC, 1], [NYLOCAS_BOSS_MAGIC_STORY, 1], [NYLOCAS_BOSS_MAGIC_HARD, 1],
    [NYLOCAS_BOSS_RANGED, 2], [NYLOCAS_BOSS_RANGED_STORY, 2], [NYLOCAS_BOSS_RANGED_HARD, 2],
]);
const WAVE_NAMES = new Set(["Nylocas Ischyros", "Nylocas Toxobolos", "Nylocas Hagios"]);
const RETRY_MESSAGE = "You have failed. The vampyres take pity on you and allow you to try again...";
const COMPLETE_MESSAGE = /Wave 'The Nylocas' \(.*\) complete!/;
/** StatsHandler.waveNaturalStalls: ticks after each wave before a full room counts as a stall. */
const WAVE_NATURAL_STALLS = [0, 4, 4, 4, 4, 16, 4, 12, 4, 12, 8, 8, 8, 8, 8, 8, 4, 12, 8, 12, 16, 8, 12, 8, 8, 8, 4, 8, 4, 4, 4];
const NYLO_LIFE_TICKS = 52;

export type Role = "mage" | "range" | "melee" | "custom";

export class Nyloer {
    lastId: number;
    type: NyloType | undefined;
    alive = true;
    readonly isSplit: boolean;
    waveSpawned: number;
    ticksAlive = 0;
    symbol = "";
    color = 0xffffffff;
    outlineColor = 0xff000000;
    readonly colorDarker = false;

    constructor(
        private readonly plugin: NyloerPlugin,
        readonly ecsId: number,
        readonly index: number,
        readonly id: number,
        readonly spawn: string,
        readonly size: NyloSize,
        readonly tickSpawned: number,
        waveNumber: number,
        lastWaveTickSpawned: number,
    ) {
        this.lastId = id;
        this.isSplit = spawn === "SPLIT";
        this.waveSpawned = this.isSplit && tickSpawned > lastWaveTickSpawned ? waveNumber + 1 : waveNumber;
        this.updateStyle(id);
    }

    incrementTicks(currentId: number): void {
        this.ticksAlive++;
        if (this.ticksAlive === NYLO_LIFE_TICKS) this.alive = false;
        if (this.lastId !== currentId) {
            this.lastId = currentId;
            this.updateStyle(currentId);
        }
    }

    bumpWave(): void {
        this.waveSpawned++;
        this.updateStyle(this.id);
    }

    updateStyle(npcId: number): void {
        const config = this.plugin.config;
        this.type = nyloTypeOf(npcId);
        if (!this.type) {
            this.color = 0xffffffff;
            this.outlineColor = 0xff000000;
            this.alive = false;
            return;
        }
        if (this.type === "melee") {
            this.color = Number(config.meleeNylocasColor()) >>> 0;
            this.outlineColor = Number(config.meleeNylocasOutlineColor()) >>> 0;
            this.symbol = String(config.meleeNylocasSymbol());
        } else if (this.type === "range") {
            this.color = Number(config.rangeNylocasColor()) >>> 0;
            this.outlineColor = Number(config.rangeNylocasOutlineColor()) >>> 0;
            this.symbol = String(config.rangeNylocasSymbol());
        } else {
            this.color = Number(config.mageNylocasColor()) >>> 0;
            this.outlineColor = Number(config.mageNylocasOutlineColor()) >>> 0;
            this.symbol = String(config.mageNylocasSymbol());
        }
        const custom = this.plugin.fontColors.get(`${this.waveSpawned}-${this.type}`);
        if (custom !== undefined) this.color = custom;
    }
}

export type Stall = { wave: number; aliveCount: number; capSize: number; totalStalls: number };
export type StatsRow = (string | number)[];

type PanelState = { role: Role | null; stalls: Stall[]; stats: StatsRow[]; presets: string; selectedPreset: string };

/**
 * Nyloer (EIKOOT/nyloer, Plugin Hub commit 9b400ec): each nylocas's wave (or a style symbol) over it in its
 * style's colour, split prefix, dim rules (presets and the Make Darker hotkey), role menu swaps and tile
 * highlights from the role buttons, and the stalls and recent-times tables, in its side panel.
 */
export class NyloerPlugin extends Plugin {
    static descriptor: PluginDescriptor = {
        name: "Nyloer",
        description: "Custom color symbols on nylocas based on type, and the wave number when nylocas are spawned",
        tags: ["tob", "nylo", "nylocas", "theatre", "wave", "swap", "role"],
        enabledByDefault: false,
        configKey: "nyloerplugin",
    };

    static config = NyloerConfig;

    private readonly configManager = inject(ConfigManager);
    private readonly clientToolbar = inject(ClientToolbar);
    readonly config = this.configManager.getConfig(NyloerConfig);
    private readonly osrsClient: OsrsClient;
    readonly widgetOverlay: WidgetOverlay;
    private navButton?: NavigationButton;
    private removeInputFilter?: () => void;

    isNylocasRegion = false;
    private isNylocasRegionLast = false;
    private pillarsSpawned = false;
    private wave1Tick = 0;
    waveNumber = 0;
    readonly nyloers: Nyloer[] = [];
    readonly nyloersIndexMap = new Map<number, Nyloer>();
    /** Each rule: [tickThreshold, dimSmalls, dimBigs]; a nylo spawned at or before the threshold, of a flagged size, dims. */
    readonly activeDimRules: [number, number, number][] = [];
    private readonly pendingDarkerEvents: [number, number, number, number, number][] = [];
    private readonly waveSpawnTicks = new Map<number, number>();
    private lastWaveTickSpawned = 0;
    fontColors = new Map<string, number>();
    private readonly deadNpcs = new Set<number>();

    currentRole: Role | null = null;
    renderMage = false;
    renderRange = false;
    renderMelee = false;
    private swaps = new Map<string, CustomSwap[]>();

    private stats = this.freshStats();
    private currentWave = 0;
    private capSize = 12;
    private ticksSinceLastWave = 0;
    private stallCount = 0;
    private w1T = -1;
    private lastNyloDeathT = -1;
    private bossSpawnT = -1;
    private bossDeathT = -1;

    private panel: PanelState = { role: null, stalls: [], stats: [], presets: "", selectedPreset: "" };
    private readonly listeners = new Set<() => void>();

    constructor(osrsClient?: OsrsClient) {
        super();
        this.osrsClient = osrsClient ?? inject<OsrsClient>(CLIENT_TOKEN);
        this.widgetOverlay = new NyloerOverlay(this);
    }

    getClient(): OsrsClient {
        return this.osrsClient;
    }

    protected async startUp(): Promise<void> {
        this.reloadSwaps();
        this.fontColors = parseFontColors(String(this.config.customFontConfig()));
        this.restoreRole();
        this.refreshPanel();
        this.navButton = createNyloerNavigationButton(this);
        this.clientToolbar.addNavigation(this.navButton);
        const input: any = (this.osrsClient as any).inputManager;
        if (input?.addInputFilter) this.removeInputFilter = input.addInputFilter(this.onInput);
    }

    protected async shutDown(): Promise<void> {
        if (this.navButton) this.clientToolbar.removeNavigation(this.navButton);
        this.navButton = undefined;
        this.removeInputFilter?.();
        this.removeInputFilter = undefined;
        this.leaveRoom();
    }

    tickCount(): number {
        return getCurrentTick();
    }

    private leaveRoom(): void {
        this.fontColors.clear();
        this.reset();
    }

    private reset(): void {
        this.waveNumber = 0;
        this.activeDimRules.length = 0;
        this.pendingDarkerEvents.length = 0;
        this.waveSpawnTicks.clear();
        this.pillarsSpawned = false;
        this.nyloers.length = 0;
        this.nyloersIndexMap.clear();
    }

    private readonly onInput = (type: string, event: MouseEvent | KeyboardEvent): boolean => {
        if (type !== "keyPressed" || !this.isStarted()) return false;
        const hotkey = Keybind.parse(String(this.config.makeDarkerHotkey()));
        if (hotkey.matches(event as KeyboardEvent)) {
            let t = this.tickCount() - 1;
            t -= (t - this.wave1Tick) % 4;
            this.activeDimRules.push([t, 1, 1]);
        }
        return false;
    };

    onConfigChanged(event: ConfigChanged): void {
        if (event.getGroup() !== NyloerConfig.group) return;
        this.fontColors = parseFontColors(String(this.config.customFontConfig()));
        this.reloadSwaps();
        this.refreshPanel();
    }

    onGameStateChanged(event: GameStateChanged): void {
        const state = event.getGameState();
        if (state === GameState.LOGIN_SCREEN || state === GameState.HOPPING) this.leaveRoom();
    }

    onGameTick(): void {
        if (this.tickCount() % 5 === 0) {
            this.isNylocasRegion = currentTobRegion(this.osrsClient) === TobRegion.NYLOCAS;
        }
        if (this.isNylocasRegion && !this.isNylocasRegionLast) {
            this.fontColors = parseFontColors(String(this.config.customFontConfig()));
        } else if (!this.isNylocasRegion && this.isNylocasRegionLast) {
            this.leaveRoom();
        }
        this.isNylocasRegionLast = this.isNylocasRegion;
        this.watchRaidState();
        if (!this.isNylocasRegion) return;
        this.processDarkerEvents();
        const ecs: any = (this.osrsClient as any).npcEcs;
        for (const nyloer of this.nyloers) {
            if (this.isDying(nyloer.index)) nyloer.alive = false;
            else if (nyloer.alive) nyloer.incrementTicks(ecs.isActive(nyloer.ecsId) ? ecs.getNpcTypeId(nyloer.ecsId) | 0 : nyloer.lastId);
        }
        this.statsTick();
    }

    onNpcSpawned(event: NpcSpawned): void {
        if (!this.isNylocasRegion) return;
        const { ecsId, index, id } = event.getNpc();
        this.deadNpcs.delete(index);
        // a room restarted in place (practice) puts up fresh pillars after waves have begun: a new room
        if (PILLARS.has(id) && (!this.pillarsSpawned || this.waveNumber > 0)) {
            if (this.waveNumber > 0) this.resetStats();
            this.reset();
            this.panel = { ...this.panel, stalls: [] };
            this.emit();
            this.pillarsSpawned = true;
            return;
        }
        if (npcName(this.osrsClient, ecsId) === undefined) return;
        if (nyloTypeOf(id) !== undefined) this.registerNyloer(ecsId, index, id);
        this.statsNpcSpawned(ecsId, index, id);
    }

    onNpcDespawned(event: NpcDespawned): void {
        const { ecsId, index, id } = event.getNpc();
        this.deadNpcs.delete(index);
        if (!this.isNylocasRegion) return;
        this.nyloersIndexMap.delete(index);
        const name = npcName(this.osrsClient, ecsId);
        if (name !== undefined && WAVE_NAMES.has(name)) {
            if (this.nyloersIndexMap.size === 0) this.lastNyloDeathT = this.tickCount();
        } else if (BOSS_DESPAWNS.has(id)) {
            this.bossDeathT = this.tickCount();
        }
    }

    onNpcChanged(event: NpcChanged): void {
        const rotation = BOSS_ROTATION.get(event.getNpc().id);
        if (rotation !== undefined) this.stats.bossRotation[rotation]++;
    }

    /** NPC.isDead(): a health bar of 0, or marked dead by Nylo Death Indicators. */
    onHealthBar(event: HealthBarEvent): void {
        if (event.type !== "npc" || event.bar.removed) return;
        if ((event.bar.health2 | 0) === 0) this.deadNpcs.add(event.serverId);
    }

    isDying(index: number): boolean {
        return this.deadNpcs.has(index) || DOOMED_NYLOS.has(index);
    }

    onChatMessage(event: ChatMessage): void {
        if (!this.isNylocasRegion || event.getType() !== 0) return;
        const message = event.getMessage();
        if (message === RETRY_MESSAGE) this.reset();
        const plain = message.replace(/<[^>]*>/g, "");
        if (COMPLETE_MESSAGE.test(plain) || plain.includes(RETRY_MESSAGE)) {
            this.addStats();
            this.resetStats();
        }
    }

    private registerNyloer(ecsId: number, index: number, id: number): void {
        const ecs: any = (this.osrsClient as any).npcEcs;
        const size = Math.max(1, ecs.getSize(ecsId) | 0);
        const scene = { x: Math.floor(ecs.getWorldX(ecsId) / 128), y: Math.floor(ecs.getWorldY(ecsId) / 128), plane: ecs.getLevel(ecsId) | 0 };
        const real = realTile(scene);
        const nyloer = new Nyloer(this, ecsId, index, id, spawnName(real.x & 63, real.y & 63, size), size === 1 ? "SMALL" : "BIG",
            this.tickCount(), this.waveNumber, this.lastWaveTickSpawned);
        if (!nyloer.isSplit && this.lastWaveTickSpawned !== this.tickCount()) this.handleNewWave(nyloer);
        this.nyloers.push(nyloer);
        this.nyloersIndexMap.set(index, nyloer);
    }

    private handleNewWave(nyloer: Nyloer): void {
        this.lastWaveTickSpawned = this.tickCount();
        this.waveNumber++;
        nyloer.bumpWave();
        this.waveSpawnTicks.set(this.waveNumber, this.tickCount());
        if (this.waveNumber === 1) this.wave1Tick = this.tickCount();
        const spawnTick = this.tickCount();
        for (const entry of parseDarkerEntries(String(this.config.darkerEntries()))) {
            if (entry.triggerWave === this.waveNumber) {
                this.pendingDarkerEvents.push([spawnTick + entry.triggerOffset, entry.wave, entry.offset, entry.dimSmalls ? 1 : 0, entry.dimBigs ? 1 : 0]);
            }
        }
    }

    private processDarkerEvents(): void {
        for (let i = this.pendingDarkerEvents.length - 1; i >= 0; i--) {
            const [fireAt, wave, offset, smalls, bigs] = this.pendingDarkerEvents[i];
            if (this.tickCount() < fireAt) continue;
            const dimSpawnTick = this.waveSpawnTicks.get(wave);
            if (dimSpawnTick === undefined) continue;
            this.activeDimRules.push([dimSpawnTick + offset, smalls, bigs]);
            this.pendingDarkerEvents.splice(i, 1);
        }
    }

    shouldDim(nyloer: Nyloer): boolean {
        if (nyloer.colorDarker) return true;
        for (const [threshold, smalls, bigs] of this.activeDimRules) {
            const sizeMatch = (nyloer.size === "SMALL" && smalls === 1) || (nyloer.size === "BIG" && bigs === 1);
            if (sizeMatch && nyloer.tickSpawned <= threshold) return true;
        }
        return false;
    }

    /* ---- role swapper */

    private reloadSwaps(): void {
        const c = this.config;
        this.swaps = new Map([
            ["mage", loadSwaps(String(c.mageRoleSwaps()), false)],
            ["mage-shift", loadSwaps(String(c.mageRoleShiftSwaps()), true)],
            ["range", loadSwaps(String(c.rangeRoleSwaps()), false)],
            ["range-shift", loadSwaps(String(c.rangeRoleShiftSwaps()), true)],
            ["melee", loadSwaps(String(c.meleeRoleSwaps()), false)],
            ["melee-shift", loadSwaps(String(c.meleeRoleShiftSwaps()), true)],
            ["custom", loadSwaps(String(c.customRoleSwaps()), false)],
            ["custom-shift", loadSwaps(String(c.customRoleShiftSwaps()), true)],
        ]);
    }

    /** RoleSwapper.swapEntries: the role's swap with the latest matching line goes on top; player menus and spell targets are left alone. */
    transformMenuEntries(entries: SimpleMenuEntry[], _context: MenuTransformContext): SimpleMenuEntry[] {
        if (!this.isStarted() || this.currentRole === null || entries.length === 0) return entries;
        const top = entries[0];
        if (this.mayNotBeLeftClick(top)) return entries;
        const swaps = this.swaps.get(ClientState.isShiftPressed() ? `${this.currentRole}-shift` : this.currentRole);
        if (!swaps) return entries;
        const index = entryToSwap(entries.map((e) => ({ option: String(e.option ?? ""), target: String(e.target ?? "") })), swaps);
        if (index <= 0) return entries;
        const swap = entries[index];
        if (this.isProtected(top) || this.isProtected(swap)) return entries;
        const out = entries.slice();
        out[0] = { ...swap, deprioritized: false };
        out[index] = top;
        return out;
    }

    private mayNotBeLeftClick(entry: SimpleMenuEntry): boolean {
        return entry.targetType === MenuTargetType.PLAYER;
    }

    private isProtected(entry: SimpleMenuEntry): boolean {
        return String(entry.option ?? "").toLowerCase() === "cast" || this.mayNotBeLeftClick(entry);
    }

    /** NyloerSidePanel._configure*Swaps: a role button selects its role (and its tile highlights), or clears it if it was selected. */
    selectRole(role: Role): void {
        const previous = this.currentRole;
        this.clearRole();
        if (previous === role) return;
        this.configManager.setConfiguration(NyloerConfig.group, "previousRole", role);
        this.currentRole = role;
        const c: any = this.config;
        this.renderMage = c[`${role}HighlightMageTiles`]() === true;
        this.renderRange = c[`${role}HighlightRangeTiles`]() === true;
        this.renderMelee = c[`${role}HighlightMeleeTiles`]() === true;
        this.panel = { ...this.panel, role };
        this.emit();
    }

    private clearRole(): void {
        this.configManager.setConfiguration(NyloerConfig.group, "previousRole", "");
        this.currentRole = null;
        this.renderMage = this.renderRange = this.renderMelee = false;
        this.panel = { ...this.panel, role: null };
        this.emit();
    }

    private restoreRole(): void {
        const previous = String(this.config.previousRole());
        this.clearRole();
        if (previous === "mage" || previous === "range" || previous === "melee" || previous === "custom") this.selectRole(previous);
    }

    /* ---- dim presets */

    selectPreset(name: string): void {
        if (name === "") {
            this.configManager.setConfiguration(NyloerConfig.group, "selectedDarkerPreset", "");
            return;
        }
        const preset = parseDarkerPresets(String(this.config.darkerPresets())).find((p) => p.name === name);
        if (!preset) return;
        this.configManager.setConfiguration(NyloerConfig.group, "darkerEntries", darkerPresetEntries(preset));
        this.configManager.setConfiguration(NyloerConfig.group, "selectedDarkerPreset", preset.name);
    }

    savePresets(presets: string): void {
        this.configManager.setConfiguration(NyloerConfig.group, "darkerPresets", presets);
        const selected = String(this.config.selectedDarkerPreset());
        const preset = parseDarkerPresets(presets).find((p) => p.name === selected);
        if (preset) this.configManager.setConfiguration(NyloerConfig.group, "darkerEntries", darkerPresetEntries(preset));
        else if (selected !== "") this.configManager.setConfiguration(NyloerConfig.group, "selectedDarkerPreset", "");
    }

    /* ---- stats (StatsHandler) */

    private freshStats() {
        return {
            stallCountPre: 0, stallCount1to12: 0, stallCount13to19: 0, stallCount21: 0, stallCount22to27: 0,
            stallCount28: 0, stallCount29: 0, stallCount30: 0, bigsAlive22: 0, bigsAlive29: 0, bigsAlive30: 0, bigsAlive31: 0,
            bossRotation: [1, 0, 0],
        };
    }

    private resetStats(): void {
        this.currentWave = 0;
        this.capSize = 12;
        this.ticksSinceLastWave = 0;
        this.stallCount = 0;
        this.stats = this.freshStats();
        this.w1T = this.lastNyloDeathT = this.bossSpawnT = this.bossDeathT = -1;
    }

    private statsTick(): void {
        if (this.currentWave > 1 && this.currentWave < 31
            && this.ticksSinceLastWave % 4 === 0 && this.ticksSinceLastWave >= WAVE_NATURAL_STALLS[this.currentWave]) {
            const alive = this.aliveWaveNylos();
            if (alive >= this.capSize) this.addStall(alive);
        }
        this.ticksSinceLastWave++;
    }

    private statsNpcSpawned(ecsId: number, index: number, id: number): void {
        const nyloer = this.nyloersIndexMap.get(index);
        if (nyloer) {
            if (!nyloer.isSplit && this.ticksSinceLastWave > 3) this.statsWaveSpawned();
        } else if (BOSS_SPAWNS.has(id)) {
            this.bossSpawnT = this.tickCount();
        }
        void ecsId;
    }

    private statsWaveSpawned(): void {
        this.currentWave++;
        this.ticksSinceLastWave = 0;
        const bigs = () => [...this.nyloersIndexMap.values()].filter((n) => n.size === "BIG").length;
        switch (this.currentWave) {
            case 1: this.w1T = this.tickCount(); break;
            case 20: this.capSize = 24; this.stats.bigsAlive22 = bigs(); break;
            case 22: this.stats.bigsAlive22 = bigs(); break;
            case 29: this.stats.bigsAlive29 = bigs(); break;
            case 30: this.stats.bigsAlive30 = bigs(); break;
            case 31: this.stats.bigsAlive31 = bigs(); break;
        }
    }

    private aliveWaveNylos(): number {
        let count = 0;
        const ecs: any = (this.osrsClient as any).npcEcs;
        for (const ecsId of ecs.getAllActiveIds()) {
            const name = npcName(this.osrsClient, ecsId);
            if (name !== undefined && WAVE_NAMES.has(name)) count++;
        }
        return count;
    }

    private addStall(alive: number): void {
        const stall: Stall = { wave: this.currentWave, aliveCount: alive, capSize: this.capSize, totalStalls: ++this.stallCount };
        const s = this.stats;
        if (stall.wave < 20) {
            s.stallCountPre++;
            if (stall.wave < 13) s.stallCount1to12++;
            else s.stallCount13to19++;
        }
        if (stall.wave === 21) s.stallCount21++;
        else if ([22, 23, 24, 26, 27].includes(stall.wave)) s.stallCount22to27++;
        else if (stall.wave === 28) s.stallCount28++;
        else if (stall.wave === 29) s.stallCount29++;
        else if (stall.wave === 30) s.stallCount30++;
        this.panel = { ...this.panel, stalls: [...this.panel.stalls, stall] };
        this.emit();
    }

    /** StatsHandler.addStats: a Recent Times row from the waves' and boss's ticks. */
    private addStats(): void {
        if (this.lastNyloDeathT === -1) return;
        const tWaves = this.lastNyloDeathT - this.w1T + 4;
        let wait = 16;
        if (tWaves % 4 !== 0) wait += 4 - (tWaves % 4);
        const tBossSpawn = tWaves + wait;
        let tBoss = 0, tTotal = 0;
        if (this.bossDeathT !== -1) {
            tBoss = this.bossDeathT - this.bossSpawnT + 2;
            if (tBoss % 4 !== 0) tBoss += 4 - (tBoss % 4);
            tTotal = tBossSpawn + tBoss;
        }
        const s = this.stats;
        const blank0 = (n: number) => (n !== 0 ? n : "");
        const blankNeg = (n: number) => (n !== -1 ? n : "");
        const row: StatsRow = [
            ticksToTime(tTotal), ticksToTime(tBoss), ticksToTime(tBossSpawn),
            blank0(s.stallCountPre), blank0(s.stallCount1to12), blank0(s.stallCount13to19), blank0(s.stallCount21),
            blank0(s.stallCount22to27), blank0(s.stallCount28), blank0(s.stallCount29), blank0(s.stallCount30),
            blankNeg(s.bigsAlive22), blankNeg(s.bigsAlive29), blankNeg(s.bigsAlive30), blankNeg(s.bigsAlive31),
        ];
        this.panel = { ...this.panel, stats: [row, ...this.panel.stats] };
        this.emit();
    }

    /** StatsHandler.onVarbitChanged: leaving the raid mid-room still adds a row. */
    private watchRaidState(): void {
        const status = (this.osrsClient as any).varManager?.getVarbit?.(6440) | 0;
        if (status !== 2 && status !== 3 && this.currentWave !== 0) {
            this.addStats();
            this.resetStats();
        }
    }

    clearStats(): void {
        this.panel = { ...this.panel, stats: [] };
        this.emit();
    }

    statsText(): string {
        const header = ["Room", "Boss", "Waves", "Pre", "1-12", "13-19", "21", "22-27", "28", "29", "30", "bigs22", "bigs29", "bigs30", "bigs31"];
        return [header.join("\t") + "\t", ...this.panel.stats.map((r) => r.join("\t"))].join("\n") + "\n";
    }

    /* ---- panel store */

    private refreshPanel(): void {
        this.panel = {
            ...this.panel,
            presets: String(this.config.darkerPresets()),
            selectedPreset: String(this.config.selectedDarkerPreset()),
        };
        this.emit();
    }

    getPanelState(): PanelState {
        return this.panel;
    }

    subscribe(listener: () => void): () => void {
        this.listeners.add(listener);
        return () => this.listeners.delete(listener);
    }

    private emit(): void {
        for (const listener of this.listeners) listener();
    }

    isLoggedIn(): boolean {
        return toRuneLiteGameState((this.osrsClient as any)?.gameState) === GameState.LOGGED_IN;
    }
}
