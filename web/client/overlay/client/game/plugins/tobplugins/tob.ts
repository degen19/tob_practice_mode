import { TOB_CLIENT_P0, TOB_CLIENT_P1, TOB_CLIENT_P2, TOB_CLIENT_P3, TOB_CLIENT_P4, TOB_CLIENT_PARTYSTATUS, TOB_CLIENT_WAVEPROGRESS_TYPE } from "@runelite/api/gameval/VarbitID";
import { baseNpcTypeId } from "../../../custom/npcs/NpcModelOverrideRegistry";
import { getEffectiveNpcType } from "../../../render/webgpu/actors/actorPacking";
import { ClientState } from "../../ClientState";
import type { OsrsClient } from "../../OsrsClient";
import { fromLocalInstance, regionIdOf, toLocalInstance, type InstanceScene, type WorldPoint } from "../../scene/worldPoint";

export enum TobRegion {
    LOBBY = 12869,
    MAIDEN = 12613,
    BLOAT = 13125,
    NYLOCAS = 13122,
    SOTETSEG = 13123,
    SOTETSEG_MAZE = 13379,
    XARPUS = 12612,
    VERZIK = 12611,
    LOOT_ROOM = 12867,
}

const TOB_REGIONS = new Set<number>(Object.values(TobRegion).filter((v): v is number => typeof v === "number"));
const PARTY_ORBS = [TOB_CLIENT_P0, TOB_CLIENT_P1, TOB_CLIENT_P2, TOB_CLIENT_P3, TOB_CLIENT_P4];

export function instanceScene(): InstanceScene {
    return {
        templates: ClientState.inInstance ? ClientState.instanceTemplateChunks : null,
        baseX: ClientState.baseX,
        baseY: ClientState.baseY,
    };
}

/** The local player's ECS slot. */
export function localPlayerIndex(client: OsrsClient): number | undefined {
    const c: any = client;
    return c.playerEcs?.getIndexForServerId?.(c.controlledPlayerServerId);
}

/**
 * A player's server tile in the scene (RuneLite's getWorldLocation inside an instance): the movement sync's tile,
 * which a forced walk moves at once, unlike the drawn position's target.
 */
export function playerSceneTile(client: OsrsClient, index: number): WorldPoint {
    const c: any = client;
    const players = c.playerEcs;
    const state = c.playerMovementSync?.getState(players.getServerIdForIndex(index));
    if (state) return { x: state.tileX | 0, y: state.tileY | 0, plane: state.level | 0 };
    return { x: players.getTargetX(index) >> 7, y: players.getTargetY(index) >> 7, plane: players.getLevel(index) | 0 };
}

/** The real-world tile a scene tile was copied from (WorldPoint.fromLocalInstance). */
export function realTile(point: WorldPoint): WorldPoint {
    return fromLocalInstance(instanceScene(), point);
}

export function sceneTiles(real: WorldPoint): WorldPoint[] {
    return toLocalInstance(instanceScene(), real);
}

/** The ToB room the local player stands in, by the region its instance was copied from. */
export function currentTobRegion(client: OsrsClient): TobRegion | undefined {
    if (!ClientState.inInstance) return undefined;
    const index = localPlayerIndex(client);
    if (index === undefined) return undefined;
    const at = realTile(playerSceneTile(client, index));
    const region = regionIdOf(at.x, at.y);
    return TOB_REGIONS.has(region) ? (region as TobRegion) : undefined;
}

export function varbit(client: OsrsClient, id: number): number {
    return (client as any).varManager?.getVarbit(id) | 0;
}

/** TOB_CLIENT_PARTYSTATUS: 0 none, 1 in a party, 2 in the raid, 3 spectating. */
export function partyStatus(client: OsrsClient): number {
    return varbit(client, TOB_CLIENT_PARTYSTATUS);
}

/** TOB_CLIENT_WAVEPROGRESS_TYPE: 0 while no fight is on, 1 in a fight, 2 while the boss can't be hurt. */
export function roomStatus(client: OsrsClient): number {
    return varbit(client, TOB_CLIENT_WAVEPROGRESS_TYPE);
}

/** The raiders in the party, by their orbs on the ToB HUD. */
export function partySize(client: OsrsClient): number {
    return PARTY_ORBS.filter((orb) => varbit(client, orb) !== 0).length;
}

export function npcId(client: OsrsClient, ecsId: number): number {
    return baseNpcTypeId((client as any).npcEcs.getNpcTypeId(ecsId) | 0);
}

export function npcName(client: OsrsClient, ecsId: number): string | undefined {
    const id = npcId(client, ecsId);
    const name = id >= 0 ? getEffectiveNpcType(client, id)?.name : undefined;
    return name && name !== "null" ? name.replace(/<[^>]*>/g, "") : undefined;
}

/** Every loaded NPC as (ecsId, server index). */
export function* npcs(client: OsrsClient): Generator<{ ecsId: number; index: number }> {
    const ecs: any = (client as any).npcEcs;
    for (const ecsId of ecs.getAllActiveIds()) yield { ecsId, index: ecs.getServerId(ecsId) | 0 };
}
