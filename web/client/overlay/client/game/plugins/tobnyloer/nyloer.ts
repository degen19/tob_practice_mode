import {
    TOB_NYLOCAS_BIG_FIGHTING_MAGIC, TOB_NYLOCAS_BIG_FIGHTING_MAGIC_HARD, TOB_NYLOCAS_BIG_FIGHTING_MAGIC_STORY,
    TOB_NYLOCAS_BIG_FIGHTING_MELEE, TOB_NYLOCAS_BIG_FIGHTING_MELEE_HARD, TOB_NYLOCAS_BIG_FIGHTING_MELEE_STORY,
    TOB_NYLOCAS_BIG_FIGHTING_RANGED, TOB_NYLOCAS_BIG_FIGHTING_RANGED_HARD, TOB_NYLOCAS_BIG_FIGHTING_RANGED_STORY,
    TOB_NYLOCAS_BIG_INCOMING_MAGIC, TOB_NYLOCAS_BIG_INCOMING_MAGIC_HARD, TOB_NYLOCAS_BIG_INCOMING_MAGIC_STORY,
    TOB_NYLOCAS_BIG_INCOMING_MELEE, TOB_NYLOCAS_BIG_INCOMING_MELEE_HARD, TOB_NYLOCAS_BIG_INCOMING_MELEE_STORY,
    TOB_NYLOCAS_BIG_INCOMING_RANGED, TOB_NYLOCAS_BIG_INCOMING_RANGED_HARD, TOB_NYLOCAS_BIG_INCOMING_RANGED_STORY,
    TOB_NYLOCAS_FIGHTING_MAGIC, TOB_NYLOCAS_FIGHTING_MAGIC_HARD, TOB_NYLOCAS_FIGHTING_MAGIC_STORY,
    TOB_NYLOCAS_FIGHTING_MELEE, TOB_NYLOCAS_FIGHTING_MELEE_HARD, TOB_NYLOCAS_FIGHTING_MELEE_STORY,
    TOB_NYLOCAS_FIGHTING_RANGED, TOB_NYLOCAS_FIGHTING_RANGED_HARD, TOB_NYLOCAS_FIGHTING_RANGED_STORY,
    TOB_NYLOCAS_INCOMING_MAGIC, TOB_NYLOCAS_INCOMING_MAGIC_HARD, TOB_NYLOCAS_INCOMING_MAGIC_STORY,
    TOB_NYLOCAS_INCOMING_MELEE, TOB_NYLOCAS_INCOMING_MELEE_HARD, TOB_NYLOCAS_INCOMING_MELEE_STORY,
    TOB_NYLOCAS_INCOMING_RANGED, TOB_NYLOCAS_INCOMING_RANGED_HARD, TOB_NYLOCAS_INCOMING_RANGED_STORY,
} from "@runelite/api/gameval/NpcID";

export type NyloType = "melee" | "range" | "mage";
export type NyloSize = "SMALL" | "BIG";

const NYLO_TYPES = new Map<number, NyloType>([
    ...[TOB_NYLOCAS_INCOMING_MELEE, TOB_NYLOCAS_BIG_INCOMING_MELEE, TOB_NYLOCAS_FIGHTING_MELEE, TOB_NYLOCAS_BIG_FIGHTING_MELEE,
        TOB_NYLOCAS_INCOMING_MELEE_STORY, TOB_NYLOCAS_BIG_INCOMING_MELEE_STORY, TOB_NYLOCAS_FIGHTING_MELEE_STORY, TOB_NYLOCAS_BIG_FIGHTING_MELEE_STORY,
        TOB_NYLOCAS_INCOMING_MELEE_HARD, TOB_NYLOCAS_BIG_INCOMING_MELEE_HARD, TOB_NYLOCAS_FIGHTING_MELEE_HARD, TOB_NYLOCAS_BIG_FIGHTING_MELEE_HARD,
    ].map((id): [number, NyloType] => [id, "melee"]),
    ...[TOB_NYLOCAS_INCOMING_RANGED, TOB_NYLOCAS_BIG_INCOMING_RANGED, TOB_NYLOCAS_FIGHTING_RANGED, TOB_NYLOCAS_BIG_FIGHTING_RANGED,
        TOB_NYLOCAS_INCOMING_RANGED_STORY, TOB_NYLOCAS_BIG_INCOMING_RANGED_STORY, TOB_NYLOCAS_FIGHTING_RANGED_STORY, TOB_NYLOCAS_BIG_FIGHTING_RANGED_STORY,
        TOB_NYLOCAS_INCOMING_RANGED_HARD, TOB_NYLOCAS_BIG_INCOMING_RANGED_HARD, TOB_NYLOCAS_FIGHTING_RANGED_HARD, TOB_NYLOCAS_BIG_FIGHTING_RANGED_HARD,
    ].map((id): [number, NyloType] => [id, "range"]),
    ...[TOB_NYLOCAS_INCOMING_MAGIC, TOB_NYLOCAS_BIG_INCOMING_MAGIC, TOB_NYLOCAS_FIGHTING_MAGIC, TOB_NYLOCAS_BIG_FIGHTING_MAGIC,
        TOB_NYLOCAS_INCOMING_MAGIC_STORY, TOB_NYLOCAS_BIG_INCOMING_MAGIC_STORY, TOB_NYLOCAS_FIGHTING_MAGIC_STORY, TOB_NYLOCAS_BIG_FIGHTING_MAGIC_STORY,
        TOB_NYLOCAS_INCOMING_MAGIC_HARD, TOB_NYLOCAS_BIG_INCOMING_MAGIC_HARD, TOB_NYLOCAS_FIGHTING_MAGIC_HARD, TOB_NYLOCAS_BIG_FIGHTING_MAGIC_HARD,
    ].map((id): [number, NyloType] => [id, "mage"]),
]);

/** NyloType.fromId: a wave nylocas's style by NPC id (big and small, every mode), or undefined. */
export function nyloTypeOf(id: number): NyloType | undefined {
    return NYLO_TYPES.get(id);
}

/** NyloerNpc.findSpawn: the lane a nylocas came from by its spawn tile inside the Nylocas region, else a split. */
export function spawnName(regionX: number, regionY: number, size: number): string {
    if (regionX === 17 && regionY === 25) return "WEST NORTH";
    if (regionX === 17 && regionY === 24) return "WEST SOUTH";
    if (regionX === 31 && regionY === 9) return "SOUTH WEST";
    if (regionX === 32 && regionY === 9) return "SOUTH EAST";
    if (regionX === 46 && regionY === 24) return "EAST SOUTH";
    if (regionX === 46 && regionY === 25) return size === 1 ? "EAST NORTH" : "EAST BIG";
    if (regionX === 18 && regionY === 25) return "WEST BIG";
    if (regionX === 32 && regionY === 10) return "SOUTH BIG";
    if (regionX === 47 && regionY === 25) return "EAST BIG 30";
    return "SPLIT";
}

/**
 * DarkerEntry: dim the nylocas of `wave` spawned up to `offset` ticks after it, when the wave `triggerWave`
 * spawns plus `triggerOffset` ticks. Written `wave:offset`, or with the trigger and the size flags after it.
 */
export type DarkerEntry = {
    wave: number;
    offset: number;
    triggerWave: number;
    triggerOffset: number;
    executionOverride: boolean;
    dimSmalls: boolean;
    dimBigs: boolean;
};

const toInt = (s: string): number => {
    const t = s.trim();
    if (!/^[+-]?\d+$/.test(t)) throw new Error(`not an integer: ${s}`);
    return Number(t);
};

export function parseDarkerEntries(config: string | null | undefined): DarkerEntry[] {
    const entries: DarkerEntry[] = [];
    if (!config || config.trim() === "") return entries;
    for (let part of config.split(",")) {
        part = part.trim();
        if (part === "") continue;
        try {
            const t = part.split(":");
            const wave = toInt(t[0]);
            const offset = toInt(t[1]);
            const executionOverride = t.length >= 4;
            const triggerWave = executionOverride ? toInt(t[2]) : wave;
            const triggerOffset = executionOverride ? toInt(t[3]) : offset;
            const dimSmalls = t.length < 5 || t[4].trim() !== "0";
            const dimBigs = t.length < 6 || t[5].trim() !== "0";
            entries.push({ wave, offset, triggerWave, triggerOffset, executionOverride, dimSmalls, dimBigs });
        } catch {
            // skip malformed entries, as Nyloer does
        }
    }
    return entries;
}

export function darkerEntryToString(e: DarkerEntry): string {
    if (e.dimSmalls && e.dimBigs) {
        return e.executionOverride ? `${e.wave}:${e.offset}:${e.triggerWave}:${e.triggerOffset}` : `${e.wave}:${e.offset}`;
    }
    const tw = e.executionOverride ? e.triggerWave : e.wave;
    const to = e.executionOverride ? e.triggerOffset : e.offset;
    return `${e.wave}:${e.offset}:${tw}:${to}:${e.dimSmalls ? "1" : "0"}:${e.dimBigs ? "1" : "0"}`;
}

export type DarkerPreset = { name: string; entries: DarkerEntry[] };

/** DarkerPreset.parseAll: `name|entries` presets joined with `;`. */
export function parseDarkerPresets(s: string | null | undefined): DarkerPreset[] {
    const result: DarkerPreset[] = [];
    if (!s || s.trim() === "") return result;
    for (let part of s.split(";")) {
        part = part.trim();
        if (part === "") continue;
        const pipe = part.indexOf("|");
        if (pipe < 0) continue;
        result.push({ name: part.slice(0, pipe).trim(), entries: parseDarkerEntries(part.slice(pipe + 1)) });
    }
    return result;
}

export function darkerPresetEntries(p: DarkerPreset): string {
    return p.entries.map(darkerEntryToString).join(",");
}

export function darkerPresetsToString(presets: readonly DarkerPreset[]): string {
    return presets.map((p) => `${p.name}|${darkerPresetEntries(p)}`).join(";");
}

/** CustomFontConfig.parse: `wave:style:#rrggbb` entries (Text.fromCSV) -> colour by `wave-style`, opaque ARGB. */
export function parseFontColors(input: string | null | undefined): Map<string, number> {
    const colors = new Map<string, number>();
    if (!input) return colors;
    for (const entry of input.split(",").map((s) => s.trim()).filter((s) => s !== "")) {
        const parts = entry.split(":");
        if (parts.length < 3) continue;
        const wave = parts[0].trim();
        if (!/^[+-]?\d+$/.test(wave)) continue;
        const color = decodeColor(parts[2].trim());
        if (color === undefined) continue;
        colors.set(`${Number(wave)}-${parts[1].trim()}`, color);
    }
    return colors;
}

/** Java's Color.decode: #rrggbb, 0xrrggbb or a decimal/octal integer; always opaque. */
function decodeColor(s: string): number | undefined {
    let n: number;
    if (/^#[0-9a-f]{1,6}$/i.test(s)) n = parseInt(s.slice(1), 16);
    else if (/^0x[0-9a-f]{1,6}$/i.test(s)) n = parseInt(s.slice(2), 16);
    else if (/^0[0-7]+$/.test(s)) n = parseInt(s, 8);
    else if (/^\d+$/.test(s)) n = Number(s);
    else return undefined;
    return (0xff000000 | (n & 0xffffff)) >>> 0;
}

/** Color.darker() twice (each channel x0.7, truncated; alpha kept). */
export function darkerTwice(argb: number): number {
    const step = (c: number) => Math.max(Math.floor(c * 0.7), 0);
    const a = (argb >>> 24) & 0xff;
    let r = (argb >>> 16) & 0xff, g = (argb >>> 8) & 0xff, b = argb & 0xff;
    r = step(step(r)); g = step(step(g)); b = step(step(b));
    return ((a << 24) | (r << 16) | (g << 8) | b) >>> 0;
}

/** StatsHandler._ticks2Time: m:ss.t, "" for 0. */
export function ticksToTime(ticks: number): string {
    if (ticks === 0) return "";
    const millis = ticks * 600;
    const tenths = String(millis % 1000).slice(0, 1);
    const minutes = Math.floor(millis / 60000) % 60;
    const seconds = Math.floor(millis / 1000) % 60;
    return `${minutes}:${String(seconds).padStart(2, "0")}.${tenths}`;
}

/** RuneLite's Text.standardize: no tags, non-breaking spaces as spaces, trimmed, lower case. */
export function standardize(s: string | null | undefined): string {
    return String(s ?? "").replace(/<[^>]*>/g, "").replace(/ /g, " ").trim().toLowerCase();
}

type MatchType = "EQUALS" | "STARTS_WITH" | "ENDS_WITH" | "CONTAINS" | "WILDCARD" | "IGNORE";

function matchTypeOf(s: string | null): MatchType {
    if (s === null) return "IGNORE";
    let star = s.indexOf("*");
    if (star === -1) return "EQUALS";
    if (star === 0) {
        if (s.length === 1) return "IGNORE";
        star = s.indexOf("*", star + 1);
        if (star === -1) return "ENDS_WITH";
        if (star === s.length - 1) return "CONTAINS";
    } else if (star === s.length - 1) {
        return "STARTS_WITH";
    }
    return "WILDCARD";
}

const escapeRegExp = (s: string) => s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");

type Matcher = { type: MatchType; text: string | null; regex?: RegExp };

function matcher(s: string | null): Matcher {
    const type = matchTypeOf(s);
    if (type === "WILDCARD") {
        const source = (s ?? "").split(/(\*)/).filter((p) => p !== "").map((p) => (p === "*" ? ".*" : escapeRegExp(p))).join("");
        return { type, text: s, regex: new RegExp(`^(?:${source})$`, "is") };
    }
    return { type, text: s === null ? null : s.replace(/\*/g, "") };
}

function matches(m: Matcher, menuText: string): boolean {
    switch (m.type) {
        case "IGNORE": return true;
        case "EQUALS": return menuText === m.text;
        case "STARTS_WITH": return menuText.startsWith(m.text ?? "");
        case "ENDS_WITH": return menuText.endsWith(m.text ?? "");
        case "CONTAINS": return menuText.includes(m.text ?? "");
        case "WILDCARD": return m.regex!.test(menuText);
    }
}

/** RoleSwapper.CustomSwap: `option,target[,topOption,topTarget]`, each with RuneLite's * wildcards. */
export class CustomSwap {
    private readonly option: Matcher;
    private readonly target: Matcher;
    private readonly topOption: Matcher;
    private readonly topTarget: Matcher;

    constructor(option: string, target: string, topOption: string | null, topTarget: string | null) {
        this.option = matcher(option);
        this.target = matcher(target);
        this.topOption = matcher(topOption);
        this.topTarget = matcher(topTarget);
    }

    static fromString(s: string): CustomSwap {
        const split = s.split(",");
        return new CustomSwap(
            split[0].toLowerCase().trim(),
            split.length > 1 ? split[1].toLowerCase().trim() : "",
            split.length > 2 ? split[2].toLowerCase().trim() : null,
            split.length > 3 ? split[3].toLowerCase().trim() : null,
        );
    }

    matches(option: string, target: string, topOption: string, topTarget: string): boolean {
        return matches(this.option, option) && matches(this.target, target)
            && matches(this.topOption, topOption) && matches(this.topTarget, topTarget);
    }
}

/** RoleSwapper.loadConfigSwaps: one swap a line; the non-shift lists end with the spec bar and quick-prayer swaps. */
export function loadSwaps(config: string, shiftSwaps: boolean): CustomSwap[] {
    const swaps = config.split("\n").filter((line) => line.trim() !== "").map(CustomSwap.fromString);
    if (!shiftSwaps) {
        swaps.push(CustomSwap.fromString("use,special attack"));
        swaps.push(CustomSwap.fromString("Activate, Quick-Prayers"));
        swaps.push(CustomSwap.fromString("Deactivate, Quick-Prayers"));
    }
    return swaps;
}

/** RoleSwapper.getEntryIndexToSwap over (option, target) pairs, top entry first: the entry to put on top, or -1. */
export function entryToSwap(entries: readonly { option: string; target: string }[], swaps: readonly CustomSwap[]): number {
    if (entries.length === 0) return -1;
    const topOption = standardize(entries[0].option);
    const topTarget = standardize(entries[0].target);
    let entryIndex = -1;
    let latest = -1;
    for (let i = 0; i < entries.length; i++) {
        const option = standardize(entries[i].option);
        const target = standardize(entries[i].target);
        const swapIndex = swaps.findIndex((s) => s.matches(option, target, topOption, topTarget));
        if (swapIndex > latest) {
            entryIndex = i;
            latest = swapIndex;
        }
    }
    return entryIndex;
}
