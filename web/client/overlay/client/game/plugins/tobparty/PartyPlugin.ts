import type { GameStateChanged } from "@runelite/api/events";
import { GameState } from "@runelite/api/GameState";
import { ConfigManager } from "@runelite/client/config/ConfigManager";
import { Plugin, type PluginDescriptor } from "@runelite/client/plugins/Plugin";
import { CLIENT_TOKEN, inject } from "@runelite/client/plugins/PluginInjector";
import type { OsrsClient } from "../../OsrsClient";
import type { WidgetOverlay } from "../ClientPluginManager";
import { localPlayerIndex } from "../tobplugins/tob";
import { PARTY_VENG_VARPS, decodeVengeance } from "../tobplugins/serverData";
import { PartyConfig } from "./PartyConfig";
import { PartyStatusOverlay } from "./PartyStatusOverlay";

/**
 * RuneLite's Party plugin for the raid, fed by the server instead of a party: the player status overlay's vengeance
 * icon over every raider (and bot) in the room who has it up.
 */
export class PartyPlugin extends Plugin {
    static descriptor: PluginDescriptor = {
        name: "Party",
        description: "Party status for your raid, from the server",
        tags: ["tob", "theatre", "party", "vengeance", "veng", "status"],
        enabledByDefault: true,
        configKey: "partyplugin",
    };

    static config = PartyConfig;
    readonly config = inject(ConfigManager).getConfig(PartyConfig);
    readonly widgetOverlay: WidgetOverlay;
    private readonly osrsClient: OsrsClient;
    /** Server indices of the raiders with vengeance up. */
    vengeance = new Set<number>();

    constructor(osrsClient?: OsrsClient) {
        super();
        this.osrsClient = osrsClient ?? inject<OsrsClient>(CLIENT_TOKEN);
        this.widgetOverlay = new PartyStatusOverlay(this);
    }

    getClient(): OsrsClient {
        return this.osrsClient;
    }

    protected async startUp(): Promise<void> {
        this.readVengeance();
    }

    protected async shutDown(): Promise<void> {
        this.vengeance = new Set();
    }

    onGameStateChanged(event: GameStateChanged): void {
        const state = event.getGameState();
        if (state === GameState.LOGIN_SCREEN || state === GameState.HOPPING) this.vengeance = new Set();
    }

    onGameTick(): void {
        this.readVengeance();
    }

    readVengeance(): void {
        const vars = (this.osrsClient as any).varManager;
        this.vengeance = decodeVengeance(PARTY_VENG_VARPS.map((id) => vars?.getVarp?.(id) | 0));
    }

    ownServerIndex(): number | undefined {
        const local = localPlayerIndex(this.osrsClient as any);
        return local === undefined ? undefined : (this.osrsClient as any).playerEcs?.getServerIdForIndex?.(local);
    }
}
