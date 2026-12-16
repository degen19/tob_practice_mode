/**
 * Per-NPC option visibility from NPC info's ops block: bit n set shows option n+1. An NPC with no entry shows them
 * all, as the client does for a newly added NPC.
 */
export const npcOpMasks = new Map<number, number>();

export function npcOpVisible(serverId: number, actionIndex: number): boolean {
    const mask = npcOpMasks.get(serverId | 0);
    return mask === undefined || (mask & (1 << actionIndex)) !== 0;
}
