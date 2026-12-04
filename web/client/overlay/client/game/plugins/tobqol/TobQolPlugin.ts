import { GameState } from "@runelite/api/GameState";
import type { ChatMessage, ConfigChanged, GameStateChanged, NpcChanged, NpcDespawned, NpcSpawned } from "@runelite/api/events";
import {
    MAIDEN_ELEMENTAL, MAIDEN_ELEMENTAL_HARD, MAIDEN_ELEMENTAL_STORY,
    TOB_MAIDEN_100, TOB_MAIDEN_100_HARD, TOB_MAIDEN_100_STORY, TOB_MAIDEN_50, TOB_MAIDEN_50_HARD, TOB_MAIDEN_50_STORY,
    TOB_MAIDEN_70, TOB_MAIDEN_70_HARD, TOB_MAIDEN_70_STORY,
    TOB_VERZIK_PHASE2_BLOODNYLOCAS, TOB_VERZIK_PHASE2_BLOODNYLOCAS_HARD, TOB_VERZIK_PHASE2_BLOODNYLOCAS_STORY,
    TOB_XARPUS_FEEDING, TOB_XARPUS_FEEDING_HARD, TOB_XARPUS_FEEDING_STORY,
    TOB_XARPUS_STATIC, TOB_XARPUS_STATIC_HARD, TOB_XARPUS_STATIC_STORY,
} from "@runelite/api/gameval/NpcID";
import { TOB_XARPUS_EXHUMED } from "@runelite/api/gameval/ObjectID";
import { ConfigManager } from "@runelite/client/config/ConfigManager";
import { Plugin, type PluginDescriptor } from "@runelite/client/plugins/Plugin";
import { TooltipManager } from "@runelite/client/ui/overlay/tooltip/TooltipManager";
import { CLIENT_TOKEN, inject } from "@runelite/client/plugins/PluginInjector";
import { subscribeActorHitsplats } from "../../ActorEventHooks";
import type { HitsplatEventPayload } from "../../GameRenderer";
import type { OsrsClient } from "../../OsrsClient";
import type { ActorMutation } from "../../ecs/ActorMutation";
import { getCurrentTick } from "../../../network/serverConnection/timing";
import { ClientState } from "../../ClientState";
import type { HealthBarEvent, WidgetOverlay } from "../ClientPluginManager";
import { healthBarScale } from "../tobplugins/healthBars";
import { RoomAttemptWatch } from "../tobplugins/serverData";
import {
    TobRegion, currentTobRegion, localPlayerIndex, npcId, npcName, partySize, partyStatus, playerSceneTile, realTile, roomStatus,
} from "../tobplugins/tob";
import { TobQolConfig } from "./TobQolConfig";
import { TobQolOverlay } from "./TobQolOverlay";
import { RoomInfoBoxOverlay, RoomTimeOverlay, type TimeOverlayHost } from "./timetracking/RoomTimeOverlays";
import { RoomTimers } from "./timetracking/RoomTimers";

/** A raid room's entry line (ToB QoL's Region.imaginaryLine): x, y, width, height, plane. */
const ENTRY_LINES = new Map<TobRegion, [number, number, number, number, number]>([
    [TobRegion.MAIDEN, [3175, 4421, 4, 1, 0]],
    [TobRegion.BLOAT, [3268, 4446, 1, 4, 0]],
    [TobRegion.NYLOCAS, [3304, 4274, 1, 4, 0]],
    [TobRegion.SOTETSEG, [3278, 4292, 4, 1, 0]],
    [TobRegion.XARPUS, [3169, 4400, 3, 1, 1]],
]);

const MAIDEN_70S = new Set([TOB_MAIDEN_100, TOB_MAIDEN_100_STORY, TOB_MAIDEN_100_HARD]);
const MAIDEN_50S = new Set([TOB_MAIDEN_70, TOB_MAIDEN_70_STORY, TOB_MAIDEN_70_HARD]);
const MAIDEN_30S = new Set([TOB_MAIDEN_50, TOB_MAIDEN_50_STORY, TOB_MAIDEN_50_HARD]);
const MAIDEN_STORY = new Set([TOB_MAIDEN_100_STORY, TOB_MAIDEN_70_STORY, TOB_MAIDEN_50_STORY]);
const MAIDEN_CRABS = new Set([MAIDEN_ELEMENTAL, MAIDEN_ELEMENTAL_STORY, MAIDEN_ELEMENTAL_HARD]);
const VERZIK_REDS = new Set([TOB_VERZIK_PHASE2_BLOODNYLOCAS, TOB_VERZIK_PHASE2_BLOODNYLOCAS_STORY, TOB_VERZIK_PHASE2_BLOODNYLOCAS_HARD]);
const XARPUS_BEFORE_P2 = new Set([
    TOB_XARPUS_STATIC, TOB_XARPUS_STATIC_STORY, TOB_XARPUS_STATIC_HARD,
    TOB_XARPUS_FEEDING, TOB_XARPUS_FEEDING_STORY, TOB_XARPUS_FEEDING_HARD,
]);
const NYLO_WAVE_NAMES = new Set(["Nylocas Ischyros", "Nylocas Toxobolos", "Nylocas Hagios"]);

/** Hitpoints.MAIDEN_MATOMENOS: story per raider, regular and hard by party size. */
const MATOMENOS_STORY_HP = 16;
const MATOMENOS_HP = { 3: 75, 4: 87, 5: 100 } as const;

/** RuneLite's Hitsplat.isMine() / isOthers() hitsplat types. */
const DAMAGE_HITSPLATS = new Set([12, 13, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 43, 44, 45, 46, 47, 53, 54, 55]);

const EXHUMED_SCAN_RADIUS = 16;

export type MaidenCrab = { ecsId: number; base: number; current: number; phaseKey: "70s" | "50s" | "30s" | "*" };
export type VerzikRed = { ecsId: number; ratio: number; scale: number; dead: boolean };

/**
 * ToB QoL (damencs/tob-qol): the Nylocas and Xarpus instance timers over your head, the red crabs'
 * hitpoints at Maiden and Verzik, and the rooms' times and splits (live, as infoboxes or in chat).
 */
export class TobQolPlugin extends Plugin {
    static descriptor: PluginDescriptor = {
        name: "ToB QoL",
        description: "Theatre of Blood Quality of Life Enhancement Features to be used throughout a raid",
        tags: ["tob", "tobqol", "of", "blood", "maiden", "bloat", "nylo", "nylocas", "sotetseg", "xarpus", "verzik", "combat", "bosses", "pvm", "pve", "damen"],
        enabledByDefault: true,
        configKey: "theatreqolplugin",
    };

    static config = TobQolConfig;

    private readonly configManager = inject(ConfigManager);
    readonly config = this.configManager.getConfig(TobQolConfig);
    private readonly osrsClient: OsrsClient;
    readonly widgetOverlay: WidgetOverlay;
    private readonly tooltips = inject(TooltipManager);
    private unsubscribeHitsplats?: () => void;
    readonly timers: RoomTimers;
    private readonly timeOverlays: [RoomTimeOverlay, RoomInfoBoxOverlay];
    private readonly onNpcMutation = (event: ActorMutation) => this.npcMutation(event);
    private readonly onPlayerMutation = (event: ActorMutation) => {
        if (event.kind === "animation") this.timers.onAnimation((this.osrsClient as any).playerEcs.getAnimSeqId(event.index) | 0, undefined);
    };

    region: TobRegion | undefined;
    private regionUpdated = false;
    private readonly attempts = new RoomAttemptWatch();
    tickCycle = -1;
    nyloTimerShown = false;
    private exhumedsSeen = false;
    readonly crabs = new Map<number, MaidenCrab>();
    readonly reds = new Map<number, VerzikRed>();
    private maidenIdAtTickStart = -1;

    constructor(osrsClient?: OsrsClient) {
        super();
        this.osrsClient = osrsClient ?? inject<OsrsClient>(CLIENT_TOKEN);
        this.widgetOverlay = new TobQolOverlay(this);
        this.timers = new RoomTimers({
            tick: () => getCurrentTick(),
            settings: () => ({
                displayRoomTimes: String(this.config.displayRoomTimes()),
                displayTimeSplits: this.config.displayTimeSplits() === true,
                roomTimeValidation: this.config.roomTimeValidation() === true,
                displayTotalTime: this.config.displayTotalTime() === true,
                trackDowns: this.config.trackDowns() === true,
            }),
            playerRealTiles: () => this.playerRealTiles(),
            sendChat: (message) => (this.osrsClient as any).addGameMessage?.(message),
        });
        const host: TimeOverlayHost = {
            timers: this.timers,
            inRaid: () => partyStatus(this.osrsClient) === 2 || partyStatus(this.osrsClient) === 3,
            displayRoomTimes: () => String(this.config.displayRoomTimes()),
            displayTimeSplitDifferences: () => this.config.displayTimeSplitDifferences() === true,
            shrunkLiveTimerDesign: () => this.config.shrunkLiveTimerDesign() === true,
            displayTotalTime: () => this.config.displayTotalTime() === true,
            mouse: () => {
                const input: any = (this.osrsClient as any).inputManager;
                const x = Number(input?.mouseX), y = Number(input?.mouseY);
                return Number.isFinite(x) && Number.isFinite(y) ? { x, y } : undefined;
            },
        };
        this.timeOverlays = [new RoomTimeOverlay(host), new RoomInfoBoxOverlay(host)];
    }

    widgetOverlays(): WidgetOverlay[] {
        return this.timeOverlays;
    }

    getClient(): OsrsClient {
        return this.osrsClient;
    }

    protected async startUp(): Promise<void> {
        this.unsubscribeHitsplats = subscribeActorHitsplats((event) => this.onActorHitsplat(event));
        (this.osrsClient as any).npcEcs?.mutationListeners?.add(this.onNpcMutation);
        (this.osrsClient as any).playerEcs?.mutationListeners?.add(this.onPlayerMutation);
        this.tooltips.add(this.timeOverlays[1].tooltipSource);
        this.reset();
        this.timers.reset();
    }

    protected async shutDown(): Promise<void> {
        this.unsubscribeHitsplats?.();
        this.unsubscribeHitsplats = undefined;
        (this.osrsClient as any).npcEcs?.mutationListeners?.delete(this.onNpcMutation);
        (this.osrsClient as any).playerEcs?.mutationListeners?.delete(this.onPlayerMutation);
        this.tooltips.remove(this.timeOverlays[1].tooltipSource);
        this.reset();
        this.timers.reset();
    }

    private reset(): void {
        this.region = undefined;
        this.regionUpdated = false;
        this.tickCycle = -1;
        this.exhumedsSeen = false;
        this.crabs.clear();
        this.reds.clear();
        this.maidenIdAtTickStart = -1;
    }

    onGameStateChanged(event: GameStateChanged): void {
        const state = event.getGameState();
        if (state === GameState.LOGIN_SCREEN) {
            this.reset();
            this.timers.reset();
        }
        if (state === GameState.LOGGED_IN && this.region === TobRegion.NYLOCAS) this.nyloTimerShown = this.config.nyloInstanceTimer() === true;
    }

    onGameTick(): void {
        const client = this.osrsClient;
        if (partyStatus(client) <= 1) {
            if (this.region !== undefined || this.tickCycle !== -1) this.reset();
            this.timers.reset();
            return;
        }
        const region = currentTobRegion(client);
        if (this.attempts.changed(client)) this.restartRoom();
        this.timers.setRegion(region, `${ClientState.baseX},${ClientState.baseY}`);
        this.timers.onGameTick(roomStatus(client));
        if (region === undefined) {
            this.reset();
            return;
        }
        if (region !== this.region) this.enterRegion(region);
        this.pruneGone();
        this.tickInstanceCycle();
        if (region === TobRegion.XARPUS) this.watchExhumeds();
        this.maidenIdAtTickStart = this.maidenId();
    }

    /** The server's Restart room (or a death putting the room back): its timers and NPC tracking start from scratch. */
    private restartRoom(): void {
        this.tickCycle = -1;
        this.exhumedsSeen = false;
        this.crabs.clear();
        this.reds.clear();
        this.maidenIdAtTickStart = -1;
        this.timers.restartRoom();
    }

    private enterRegion(region: TobRegion): void {
        const leftSotetseg = (this.region === TobRegion.SOTETSEG || this.region === TobRegion.SOTETSEG_MAZE)
            && region !== TobRegion.SOTETSEG && region !== TobRegion.SOTETSEG_MAZE;
        if (leftSotetseg || region !== this.region) this.regionUpdated = true;
        this.region = region;
        this.exhumedsSeen = false;
        this.crabs.clear();
        this.reds.clear();
        if (region === TobRegion.NYLOCAS) this.nyloTimerShown = this.config.nyloInstanceTimer() === true;
    }

    /** Drops NPCs that left without a despawn (an instance rebuild), or whose slot another NPC now holds. */
    private pruneGone(): void {
        const ecs: any = (this.osrsClient as any).npcEcs;
        for (const map of [this.crabs, this.reds] as Map<number, { ecsId: number }>[]) {
            for (const [index, npc] of map) {
                if (!ecs.isActive(npc.ecsId) || (ecs.getServerId(npc.ecsId) | 0) !== index) map.delete(index);
            }
        }
    }

    /** InstanceService.tick: the cycle starts at 3 on the tick a raider first stands on the room's entry line. */
    private tickInstanceCycle(): void {
        const client = this.osrsClient;
        if (this.regionUpdated && roomStatus(client) === 0) {
            const line = this.region !== undefined ? ENTRY_LINES.get(this.region) : undefined;
            if (!line) {
                this.regionUpdated = false;
                this.tickCycle = -1;
                return;
            }
            const players: any = (client as any).playerEcs;
            for (const index of players.getAllActiveIndices()) {
                const at = realTile(playerSceneTile(client, index));
                const [x, y, w, h, plane] = line;
                if (at.plane === plane && at.x >= x && at.x < x + w && at.y >= y && at.y < y + h) {
                    this.regionUpdated = false;
                    this.tickCycle = 2;
                    break;
                }
            }
        }
        if (this.tickCycle === -1) return;
        this.tickCycle = (this.tickCycle + 1) % 4;
    }

    /** The first exhumed in the Xarpus room ends the cycle (ToB QoL's ExhumedTracker). */
    private watchExhumeds(): void {
        if (this.exhumedsSeen) return;
        const client = this.osrsClient;
        const geom = client.sceneGeometry;
        const index = localPlayerIndex(client);
        if (!geom || index === undefined) return;
        const me = playerSceneTile(client, index);
        for (let dx = -EXHUMED_SCAN_RADIUS; dx <= EXHUMED_SCAN_RADIUS; dx++) {
            for (let dy = -EXHUMED_SCAN_RADIUS; dy <= EXHUMED_SCAN_RADIUS; dy++) {
                if (geom.locsAtTile(me.x + dx, me.y + dy, me.plane).some((loc) => loc.id === TOB_XARPUS_EXHUMED)) {
                    this.exhumedsSeen = true;
                    this.tickCycle = -1;
                    return;
                }
            }
        }
    }

    private maidenId(): number {
        for (const ecsId of (this.osrsClient as any).npcEcs.getAllActiveIds()) {
            const id = npcId(this.osrsClient, ecsId);
            if (MAIDEN_70S.has(id) || MAIDEN_50S.has(id) || MAIDEN_30S.has(id)) return id;
        }
        return -1;
    }

    xarpusNpc(): number | undefined {
        for (const ecsId of (this.osrsClient as any).npcEcs.getAllActiveIds()) {
            if (XARPUS_BEFORE_P2.has(npcId(this.osrsClient, ecsId))) return ecsId;
        }
        return undefined;
    }

    /** Whether the instance timer shows this frame, in the Nylocas or Xarpus room. */
    showInstanceTimer(): boolean {
        if (this.tickCycle === -1) return false;
        if (this.region === TobRegion.NYLOCAS) return this.nyloTimerShown;
        if (this.region === TobRegion.XARPUS) return this.config.xarpusInstanceTimer() === true && this.xarpusNpc() !== undefined;
        return false;
    }

    onNpcSpawned(event: NpcSpawned): void {
        const { ecsId, index, id } = event.getNpc();
        const region = currentTobRegion(this.osrsClient);
        const ecs: any = (this.osrsClient as any).npcEcs;
        const size = Math.max(1, ecs.getSize(ecsId) | 0);
        const scene = { x: Math.floor(ecs.getWorldX(ecsId) / 128), y: Math.floor(ecs.getWorldY(ecsId) / 128), plane: ecs.getLevel(ecsId) | 0 };
        // a room's NPCs arrive before its first tick: the region is known by then, as RuneLite's instance is
        const status = partyStatus(this.osrsClient);
        if (status === 2 || status === 3) this.timers.setRegion(region, `${ClientState.baseX},${ClientState.baseY}`);
        this.timers.onNpcSpawned(index, id, npcName(this.osrsClient, ecsId), size, realTile(scene));
        if (region === TobRegion.NYLOCAS && this.nyloTimerShown) {
            const name = npcName(this.osrsClient, ecsId);
            if (name && NYLO_WAVE_NAMES.has(name)) this.nyloTimerShown = false;
        }
        if (region === TobRegion.MAIDEN && MAIDEN_CRABS.has(id)) {
            const base = this.matomenosHp();
            this.crabs.set(index, { ecsId, base, current: base, phaseKey: this.phaseKey() });
        }
        if (region === TobRegion.VERZIK && VERZIK_REDS.has(id) && !this.reds.has(index)) {
            this.reds.set(index, { ecsId, ratio: -1, scale: -1, dead: false });
        }
    }

    onNpcChanged(event: NpcChanged): void {
        const { ecsId, index, id } = event.getNpc();
        this.timers.onNpcChanged(id, npcName(this.osrsClient, ecsId));
        if (!VERZIK_REDS.has(id)) this.reds.delete(index);
    }

    onNpcDespawned(event: NpcDespawned): void {
        const { index, id } = event.getNpc();
        this.timers.onNpcDespawned(index, id);
        this.crabs.delete(index);
        this.reds.delete(index);
    }

    onChatMessage(event: ChatMessage): void {
        if (event.getType() !== 0) return;
        this.timers.onChatMessage(event.getMessage().replace(/<[^>]*>/g, ""));
    }

    onConfigChanged(event: ConfigChanged): void {
        if (event.getGroup() === TobQolConfig.group && event.getKey() === "displayTimeSplits") {
            this.timers.onSplitsShownChanged(this.config.displayTimeSplits() === true);
        }
    }

    private npcMutation(event: ActorMutation): void {
        if (event.kind !== "animation" && event.kind !== "overhead") return;
        const ecs: any = (this.osrsClient as any).npcEcs;
        const name = npcName(this.osrsClient, event.index);
        if (event.kind === "animation") this.timers.onAnimation(ecs.getSeqId(event.index) | 0, name ?? "");
        else if (event.text) this.timers.onOverheadText(name);
    }

    private *playerRealTiles(): Generator<{ x: number; y: number }> {
        const players: any = (this.osrsClient as any).playerEcs;
        for (const index of players.getAllActiveIndices()) yield realTile(playerSceneTile(this.osrsClient, index));
    }

    onHealthBar(event: HealthBarEvent): void {
        if (event.type !== "npc" || event.bar.removed) return;
        const red = this.reds.get(event.serverId);
        if (!red) return;
        const scale = healthBarScale(this.osrsClient, event.bar.id);
        const ratio = event.bar.health2;
        if (ratio === 0) red.dead = true;
        if (!(scale > 0) || !(ratio > 0)) return;
        red.scale = scale;
        red.ratio = red.ratio > 0 ? Math.min(red.ratio, ratio) : ratio;
    }

    private onActorHitsplat(event: HitsplatEventPayload): void {
        if (event.targetType !== "npc" || !DAMAGE_HITSPLATS.has(event.style ?? -1)) return;
        const crab = this.crabs.get(event.targetId);
        if (crab) crab.current = Math.max(0, crab.current - (event.damage | 0));
    }

    /** MaidenPhase.compose on Maiden as she was before this tick: the proc a crab spawning now came from. */
    private phaseKey(): MaidenCrab["phaseKey"] {
        const id = this.maidenIdAtTickStart;
        if (MAIDEN_70S.has(id)) return "70s";
        if (MAIDEN_50S.has(id)) return "50s";
        if (MAIDEN_30S.has(id)) return "30s";
        return "*";
    }

    private matomenosHp(): number {
        const size = partySize(this.osrsClient);
        if (MAIDEN_STORY.has(this.maidenIdAtTickStart)) return MATOMENOS_STORY_HP * Math.max(1, size);
        return size >= 5 ? MATOMENOS_HP[5] : size === 4 ? MATOMENOS_HP[4] : MATOMENOS_HP[3];
    }

    crabColor(crab: MaidenCrab): number {
        if (crab.phaseKey === "70s") return Number(this.config.maiden70sColor());
        if (crab.phaseKey === "50s") return Number(this.config.maiden50sColor());
        if (crab.phaseKey === "30s") return Number(this.config.maiden30sColor());
        return 0xffffffff;
    }
}
