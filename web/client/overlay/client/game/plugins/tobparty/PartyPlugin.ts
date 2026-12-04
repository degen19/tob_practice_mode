import type { ConfigChanged, GameStateChanged } from "@runelite/api/events";
import { GameState } from "@runelite/api/GameState";
import { ConfigManager } from "@runelite/client/config/ConfigManager";
import { Keybind } from "@runelite/client/config/Keybind";
import { Plugin, type PluginDescriptor } from "@runelite/client/plugins/Plugin";
import { CLIENT_TOKEN, inject } from "@runelite/client/plugins/PluginInjector";
import { menuAction } from "../../../ui/menu/MenuAction";
import type { MenuActionData } from "../../../ui/menu/menuEvents";
import { MenuOpcode } from "../../../ui/menu/MenuState";
import { ClientState } from "../../ClientState";
import type { OsrsClient } from "../../OsrsClient";
import type { WidgetOverlay } from "../ClientPluginManager";
import { localPlayerIndex, partyStatus } from "../tobplugins/tob";
import {
    PARTY_PING_FROM_VARPS,
    PARTY_PING_VARPS,
    PARTY_VENG_VARPS,
    TOB_PING_COMPONENT,
    decodePartyPing,
    decodeVengeance,
    memberColor,
    pingSlot,
} from "../tobplugins/serverData";
import { PartyConfig } from "./PartyConfig";
import { PartyPingOverlay } from "./PartyPingOverlay";
import { PartyStatusOverlay } from "./PartyStatusOverlay";

/** TOB_CLIENT_PARTYSTATUS while in the raid: the raiders the server takes pings from. */
const IN_RAID = 2;
/** The sound PartyPlugin plays on a ping. */
const PING_SOUND = 3790;
/** PartyPlugin's colour for a member it has no data for. */
const NO_MEMBER_COLOR = 0xff0000;

export type TilePing = { x: number; y: number; plane: number; color: number; at: number };

/**
 * RuneLite's Party plugin for the raid, fed by the server instead of a party: the player status overlay's vengeance
 * icon over every raider (and bot) in the room who has it up, and tile pings (hold the ping hotkey and click a tile),
 * which go to the server as a click on the raid's `tob_ping` button and come back to everyone in the room.
 */
export class PartyPlugin extends Plugin {
    static descriptor: PluginDescriptor = {
        name: "Party",
        description: "Party status and tile pings for your raid, from the server",
        tags: ["tob", "theatre", "party", "vengeance", "veng", "status", "ping", "tile"],
        enabledByDefault: true,
        configKey: "partyplugin",
    };

    static config = PartyConfig;
    readonly config = inject(ConfigManager).getConfig(PartyConfig);
    private readonly overlays: WidgetOverlay[];
    private readonly osrsClient: OsrsClient;
    /** Server indices of the raiders with vengeance up. */
    vengeance = new Set<number>();
    readonly pendingPings: TilePing[] = [];
    private readonly lastFrom = new Map<number, number>();
    private hotkeyPressed = false;
    private removeInputFilter?: () => void;

    constructor(osrsClient?: OsrsClient) {
        super();
        this.osrsClient = osrsClient ?? inject<OsrsClient>(CLIENT_TOKEN);
        this.overlays = [new PartyStatusOverlay(this), new PartyPingOverlay(this)];
    }

    widgetOverlays(): WidgetOverlay[] {
        return this.overlays;
    }

    getClient(): OsrsClient {
        return this.osrsClient;
    }

    protected async startUp(): Promise<void> {
        this.readVengeance();
        this.baselinePings();
        const input: any = (this.osrsClient as any).inputManager;
        if (input?.addInputFilter) this.removeInputFilter = input.addInputFilter(this.onInput);
        if (typeof window !== "undefined") window.addEventListener("blur", this.onBlur);
    }

    protected async shutDown(): Promise<void> {
        this.removeInputFilter?.();
        this.removeInputFilter = undefined;
        if (typeof window !== "undefined") window.removeEventListener("blur", this.onBlur);
        this.hotkeyPressed = false;
        this.vengeance = new Set();
        this.pendingPings.length = 0;
        this.lastFrom.clear();
    }

    onGameStateChanged(event: GameStateChanged): void {
        const state = event.getGameState();
        if (state === GameState.LOGIN_SCREEN || state === GameState.HOPPING) {
            this.vengeance = new Set();
            this.pendingPings.length = 0;
            this.lastFrom.clear();
        }
    }

    onConfigChanged(event: ConfigChanged): void {
        if (event.getGroup() === PartyConfig.group && event.getKey() === "pingHotkey") this.hotkeyPressed = false;
    }

    onGameTick(): void {
        this.readVengeance();
        this.readPings(performance.now());
    }

    private varp(id: number): number {
        return (this.osrsClient as any).varManager?.getVarp?.(id) | 0;
    }

    readVengeance(): void {
        this.vengeance = decodeVengeance(PARTY_VENG_VARPS.map((id) => this.varp(id)));
    }

    private baselinePings(): void {
        for (const id of PARTY_PING_FROM_VARPS) this.lastFrom.set(id, this.varp(id));
    }

    /** RuneLite's onTilePing for each ping pair whose sender varp changed, oldest serial first. */
    readPings(now: number): void {
        const fresh: { serial: number; index: number; x: number; y: number; plane: number }[] = [];
        PARTY_PING_FROM_VARPS.forEach((id, i) => {
            const from = this.varp(id);
            const last = this.lastFrom.get(id);
            this.lastFrom.set(id, from);
            if (last === undefined || last === from) return;
            const ping = decodePartyPing(this.varp(PARTY_PING_VARPS[i]), from);
            if (ping) fresh.push(ping);
        });
        if (fresh.length === 0 || this.config.pings() !== true) return;
        fresh.sort((a, b) => a.serial - b.serial);
        const players: any = (this.osrsClient as any).playerEcs;
        for (const ping of fresh) {
            const slot = players?.getIndexForServerId?.(ping.index);
            const name = slot === undefined ? undefined : players.getName?.(slot);
            const color = name ? memberColor(name) : NO_MEMBER_COLOR;
            this.pendingPings.push({ x: ping.x, y: ping.y, plane: ping.plane, color, at: now });
            if (this.config.sounds() === true && ping.plane === this.localPlane() && this.inScene(ping.x, ping.y)) {
                (this.osrsClient as any).soundEffectSystem?.playSoundEffect?.(PING_SOUND, {});
            }
        }
    }

    private localPlane(): number | undefined {
        const index = localPlayerIndex(this.osrsClient as any);
        return index === undefined ? undefined : (this.osrsClient as any).playerEcs?.getLevel?.(index) | 0;
    }

    private inScene(x: number, y: number): boolean {
        const sx = x - (ClientState.baseX | 0), sy = y - (ClientState.baseY | 0);
        return sx >= 0 && sy >= 0 && sx < 104 && sy < 104;
    }

    private hotkey(): Keybind {
        const value: unknown = this.config.pingHotkey();
        return value instanceof Keybind ? value : Keybind.parse(String(value));
    }

    private readonly onBlur = (): void => {
        this.hotkeyPressed = false;
    };

    private readonly onInput = (type: string, event: MouseEvent | KeyboardEvent): boolean => {
        if (type === "keyPressed") {
            if (this.hotkey().matches(event as KeyboardEvent)) this.hotkeyPressed = true;
        } else if (type === "keyReleased") {
            if (this.hotkey().releasedBy(event as KeyboardEvent)) this.hotkeyPressed = false;
        }
        return false;
    };

    /** PartyPlugin.onMenuOptionClicked: with the hotkey held, a click on a tile pings it instead. */
    onMenuOptionClicked(action: MenuActionData): boolean {
        if (action.param1 === TOB_PING_COMPONENT && action.opcode === MenuOpcode.CC_OP) return false;
        if (!this.hotkeyPressed || (this.osrsClient as any).menuOpen || this.config.pings() !== true) return false;
        if (partyStatus(this.osrsClient) !== IN_RAID) return false;
        const tile = (this.osrsClient as any).selectedSceneTile as { tileX: number; tileY: number } | undefined;
        if (!tile) return false;
        this.sendPing((tile.tileX | 0) - (ClientState.baseX | 0), (tile.tileY | 0) - (ClientState.baseY | 0));
        return true;
    }

    /** The ping as two clicks on `tob_ping:ping`: op 1 on the tile's scene x, op 2 on its y. */
    sendPing(sceneX: number, sceneY: number): void {
        menuAction(pingSlot(sceneX), TOB_PING_COMPONENT, MenuOpcode.CC_OP, 1, -1, "", "", 0, 0);
        menuAction(pingSlot(sceneY), TOB_PING_COMPONENT, MenuOpcode.CC_OP, 2, -1, "", "", 0, 0);
    }

    ownServerIndex(): number | undefined {
        const local = localPlayerIndex(this.osrsClient as any);
        return local === undefined ? undefined : (this.osrsClient as any).playerEcs?.getServerIdForIndex?.(local);
    }
}
