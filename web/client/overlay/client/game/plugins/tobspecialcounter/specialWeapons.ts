/**
 * RuneLite's SpecialWeapon (client 1.13.7), in its order: the server sends a weapon's index here
 * (enum.tob_special_counter_weapons). `damage` weapons add up their damage, the others count hits.
 */
export type SpecialWeapon = {
    name: string;
    items: readonly number[];
    damage: boolean;
    threshold?: string;
    /** computeDrainPercent on a hit: what's left of the target's defence. */
    drain?: number;
};

export const SPECIAL_WEAPONS: readonly SpecialWeapon[] = [
    { name: "Dragon Warhammer", items: [13576, 28035], damage: false, threshold: "dragonWarhammerThreshold", drain: 0.7 },
    { name: "Arclight", items: [19675], damage: false, threshold: "arclightThreshold" },
    { name: "Darklight", items: [6746], damage: false, threshold: "darklightThreshold" },
    { name: "Bandos Godsword", items: [11804, 20370], damage: true, threshold: "bandosGodswordThreshold" },
    { name: "Barrelchest Anchor", items: [10887], damage: true },
    { name: "Bone Dagger", items: [8872, 8874, 8876, 8878], damage: true },
    { name: "Dorgeshuun Crossbow", items: [8880], damage: true },
    { name: "Dinh's Bulwark", items: [21015], damage: false, threshold: "bulwarkThreshold" },
    { name: "Accursed Sceptre", items: [27665, 27679], damage: false },
    { name: "Tonalztics of Ralos", items: [28922], damage: true },
    { name: "Elder Maul", items: [21003, 27100], damage: false, threshold: "elderMaulThreshold", drain: 0.65 },
    { name: "Seercull", items: [6724], damage: true },
    { name: "Emberlight", items: [29589], damage: false, threshold: "emberlightThreshold" },
    { name: "Eye of Ayak", items: [31113], damage: true, threshold: "ayakThreshold" },
];

/** SpecialCounter.buildTooltip. */
export function specTooltipLine(weapon: SpecialWeapon, value: number): string {
    if (weapon.damage) return `${weapon.name} special has hit ${value} total.`;
    return `${weapon.name} special has hit ${value} ${value === 1 ? "time" : "times"}.`;
}

export type Counter = { weapon: number; count: number; party: Map<string, number> };

/**
 * SpecialCounterPlugin's counters: per weapon, everyone's hits (or damage) on the boss being specced, with each
 * raider's share. A spec on an NPC it hasn't counted yet, or that NPC dying, starts them over.
 */
export class SpecCounters {
    readonly counters = new Map<number, Counter>();
    private readonly targets = new Set<number>();
    /** PercentageInfobox: what's left of the target's defence (1 = untouched), and the weapon that first drained it. */
    drain = 1;
    drainWeapon: number | undefined;

    /**
     * A spec: a hit adds 1 (or its damage) to its weapon's counter under `who`, and drains defence for the Dragon
     * warhammer and Elder maul; a miss (0) counts nothing. A spec on a new NPC starts everything over. Returns the
     * counter it added to, or undefined for a miss.
     */
    add(weapon: number, damage: number, target: number, who: string): Counter | undefined {
        const w = SPECIAL_WEAPONS[weapon];
        if (!w) return undefined;
        if (!this.targets.has(target)) {
            if (this.targets.size > 0) this.clear();
            this.targets.add(target);
        }
        if (damage <= 0) return undefined;
        if (w.drain !== undefined) {
            this.drain = Math.fround(this.drain * Math.fround(w.drain));
            this.drainWeapon ??= weapon;
        }
        const hit = w.damage ? damage : 1;
        let c = this.counters.get(weapon);
        if (!c) this.counters.set(weapon, (c = { weapon, count: 0, party: new Map() }));
        c.count += hit;
        c.party.set(who, (c.party.get(who) ?? 0) + hit);
        return c;
    }

    /** PercentageInfobox.getText: the defence taken off, as a whole percent. */
    drainText(): string {
        return `${Math.trunc(Math.fround(Math.fround(1 - this.drain) * 100))}%`;
    }

    npcDied(index: number): void {
        if (this.targets.has(index)) this.clear();
    }

    clear(): void {
        this.counters.clear();
        this.targets.clear();
        this.drain = 1;
        this.drainWeapon = undefined;
    }

    /** SpecialCounter.getTooltip: the total, then each raider's share. */
    tooltip(c: Counter): string {
        const w = SPECIAL_WEAPONS[c.weapon];
        let out = specTooltipLine(w, c.count);
        for (const [who, value] of c.party) out += `</br>${who}: ${specTooltipLine(w, value)}`;
        return out;
    }
}

/** sendNotification: a weapon's count at or past its threshold (0 disables it). */
export function thresholdReached(threshold: number, count: number): boolean {
    return threshold > 0 && count >= threshold;
}

export function thresholdMessage(weapon: SpecialWeapon): string {
    return `${weapon.name} special attack threshold reached!`;
}
