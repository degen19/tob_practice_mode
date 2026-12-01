import {
    NYLOCAS_BOSS_SPAWNING, NYLOCAS_BOSS_SPAWNING_HARD, NYLOCAS_BOSS_SPAWNING_STORY, NYLOCAS_MINIBOSS_MELEE_HARD,
    TOB_NYLOCAS_SUPPORT, TOB_NYLOCAS_SUPPORT_HARD, TOB_NYLOCAS_SUPPORT_STORY, TOB_SOTETSEG_COMBAT,
    TOB_SOTETSEG_COMBAT_HARD, TOB_SOTETSEG_COMBAT_STORY, TOB_VERZIK_PHASE2_BLOODNYLOCAS,
    TOB_VERZIK_PHASE2_BLOODNYLOCAS_HARD, TOB_VERZIK_PHASE2_BLOODNYLOCAS_STORY, TOB_XARPUS_COMBAT,
    TOB_XARPUS_COMBAT_HARD, TOB_XARPUS_COMBAT_STORY, TOB_XARPUS_FEEDING, TOB_XARPUS_FEEDING_HARD,
    TOB_XARPUS_FEEDING_STORY, VERZIK_PHASE1, VERZIK_PHASE1_HARD, VERZIK_PHASE1_STORY,
} from "@runelite/api/gameval/NpcID";
import {
    HUMAN_TELEPORT_OTHER_IMPACT, TOB_BLOAT_SLEEP, VERZIK_PHASE2_DEATH,
} from "@runelite/api/gameval/AnimationID";
import { TobRegion } from "../../tobplugins/tob";
import { RoomData, formatDiff, formatTime, infoboxText, isChat, isInfobox, item } from "./roomData";

const PILLARS = new Set([TOB_NYLOCAS_SUPPORT_STORY, TOB_NYLOCAS_SUPPORT, TOB_NYLOCAS_SUPPORT_HARD]);
const NYLO_BOSS_DROPPING = new Set([NYLOCAS_BOSS_SPAWNING_STORY, NYLOCAS_BOSS_SPAWNING, NYLOCAS_BOSS_SPAWNING_HARD]);
const NYLO_DEMI_MELEE = new Set([NYLOCAS_MINIBOSS_MELEE_HARD]);
const SOTETSEG_CLICKABLE = new Set([TOB_SOTETSEG_COMBAT_STORY, TOB_SOTETSEG_COMBAT, TOB_SOTETSEG_COMBAT_HARD]);
const XARPUS_P1 = new Set([TOB_XARPUS_FEEDING_STORY, TOB_XARPUS_FEEDING, TOB_XARPUS_FEEDING_HARD]);
const XARPUS_P23 = new Set([TOB_XARPUS_COMBAT_STORY, TOB_XARPUS_COMBAT, TOB_XARPUS_COMBAT_HARD]);
const VERZIK_P1 = new Set([VERZIK_PHASE1_STORY, VERZIK_PHASE1, VERZIK_PHASE1_HARD]);
const VERZIK_REDS = new Set([TOB_VERZIK_PHASE2_BLOODNYLOCAS_STORY, TOB_VERZIK_PHASE2_BLOODNYLOCAS, TOB_VERZIK_PHASE2_BLOODNYLOCAS_HARD]);

const NYLO_WAVE_NAMES = new Set(["Nylocas Ischyros", "Nylocas Toxobolos", "Nylocas Hagios"]);
const NYLO_WAVES_TOTAL = 31;
const NYLO_LIFE = 52;
/** NylocasConstants.NYLOCAS_VALID_SPAWNS: the lane tiles (region-local), big and small. */
const NYLO_SPAWNS = new Set(["17,24", "17,25", "18,24", "18,25", "31,9", "31,10", "32,9", "32,10", "46,24", "46,25", "47,24", "47,25"]);

/** The room-complete game messages, tags stripped (the rooms' *_WAVE patterns). */
const WAVE_COMPLETE: ReadonlyArray<[TobRegion, RegExp]> = [
    [TobRegion.MAIDEN, /Wave 'The Maiden of Sugadinti' \(.*\) complete!/],
    [TobRegion.BLOAT, /Wave 'The Pestilent Bloat' \(.*\) complete!/],
    [TobRegion.NYLOCAS, /Wave 'The Nylocas' \(.*\) complete!/],
    [TobRegion.SOTETSEG, /Wave 'Sotetseg' \(.*\) complete!/],
    [TobRegion.XARPUS, /Wave 'Xarpus' \(.*\) complete!/],
    [TobRegion.VERZIK, /Wave 'The Final Challenge' \(.*\) complete!/],
];

/** The bosses' infobox images (the rooms' BOSS_IMAGE item ids) and names. */
const ROOM_BOXES: Partial<Record<TobRegion, { name: string; image: number }>> = {
    [TobRegion.MAIDEN]: { name: "Maiden", image: 25748 },
    [TobRegion.BLOAT]: { name: "Bloat", image: 25749 },
    [TobRegion.NYLOCAS]: { name: "Nylocas", image: 25750 },
    [TobRegion.SOTETSEG]: { name: "Sotetseg", image: 25751 },
    [TobRegion.XARPUS]: { name: "Xarpus", image: 25752 },
    [TobRegion.VERZIK]: { name: "Verzik", image: 22473 },
};
/** ItemID.WATCH. */
export const TOTAL_TIME_IMAGE = 2575;

export type RoomInfoBox = { name: string; image: number; text: string; tooltip: string };

export type TimerSettings = {
    displayRoomTimes: string;
    displayTimeSplits: boolean;
    roomTimeValidation: boolean;
    displayTotalTime: boolean;
    trackDowns: boolean;
};

export type TimerHost = {
    tick(): number;
    settings(): TimerSettings;
    /** Every loaded player's real tile (the instance's template coordinates). */
    playerRealTiles(): Iterable<{ x: number; y: number }>;
    sendChat(message: string): void;
};

const red = (text: string) => `<col=ff0000>${text}</col>`;

/**
 * ToB QoL's time tracking (the rooms' handlers, RoomDataHandler, RoomInfoBox): each room's live time and splits, kept
 * from the room's start trigger to its "Wave '...' complete!" message, with infoboxes and chat lines at the end.
 * Starts that come only from the room status (TOB_CLIENT_WAVEPROGRESS_TYPE) are marked `*`: just the room's time.
 */
export class RoomTimers {
    readonly data = new RoomData();
    readonly infoBoxes: RoomInfoBox[] = [];
    totalBox: RoomInfoBox | undefined;
    /** What each room's infobox added to the total time, taken back off if that room is restarted. */
    private readonly roomTotals = new Map<string, number>();
    private region: TobRegion | undefined;
    private previousRegion: TobRegion | undefined;
    private instanceKey = "";

    private considerCrabs = true;
    private downs = 0;
    private wave = 0;
    private waveSpawned = false;
    private demiCount = 0;
    private readonly nylos = new Map<number, number>();
    private considerTeleport = true;

    constructor(private readonly host: TimerHost) {}

    reset(): void {
        this.data.clear();
        this.data.totalTime = 0;
        this.infoBoxes.length = 0;
        this.totalBox = undefined;
        this.roomTotals.clear();
        this.region = this.previousRegion = undefined;
        this.instanceKey = "";
        this.resetRoom();
    }

    private resetRoom(): void {
        this.considerCrabs = true;
        this.downs = 0;
        this.wave = 0;
        this.waveSpawned = false;
        this.demiCount = 0;
        this.nylos.clear();
        this.considerTeleport = true;
    }

    private clearRoom(): void {
        this.data.clear();
        this.resetRoom();
    }

    /** Restart room: this attempt's splits go, and so do the room's infobox and its share of the total. */
    restartRoom(): void {
        const region = this.region === TobRegion.SOTETSEG_MAZE ? TobRegion.SOTETSEG : this.region;
        const box = region === undefined ? undefined : ROOM_BOXES[region];
        if (box) {
            const i = this.infoBoxes.findIndex((b) => b.name === box.name);
            if (i >= 0) this.infoBoxes.splice(i, 1);
            this.data.totalTime -= this.roomTotals.get(box.name) ?? 0;
            this.roomTotals.delete(box.name);
            if (this.totalBox) this.totalBox = this.data.totalTime > 0 ? { ...this.totalBox, text: infoboxText(formatTime(this.data.totalTime)) } : undefined;
        }
        this.clearRoom();
    }

    private time(): number {
        return this.data.getTime(this.host.tick());
    }

    private hiddenSplit(): boolean {
        return !this.host.settings().displayTimeSplits;
    }

    /**
     * The plugin's region bookkeeping (TheatreQOLPlugin.onGameTick): a new room clears the splits, except stepping
     * into Sotetseg's maze or onto Maiden from outside the raid. A new instance of the same room (a room restarted
     * in place, which the practice server does) is a new room too.
     */
    setRegion(region: TobRegion | undefined, instanceKey: string): void {
        this.region = region;
        const sote = region === TobRegion.SOTETSEG || region === TobRegion.SOTETSEG_MAZE;
        if (region !== this.previousRegion) {
            const intoMaze = region === TobRegion.SOTETSEG_MAZE && this.previousRegion === TobRegion.SOTETSEG;
            const ontoMaiden = region === TobRegion.MAIDEN && this.previousRegion === undefined;
            if (intoMaze || ontoMaiden) {
                this.instanceKey = instanceKey;
                return;
            }
            this.clearRoom();
            this.previousRegion = region;
        } else if (!sote && region !== undefined && this.instanceKey !== "" && instanceKey !== this.instanceKey) {
            this.clearRoom();
        }
        this.instanceKey = instanceKey;
    }

    private crossedLine(x: number, y0: number, y1: number): boolean {
        for (const p of this.host.playerRealTiles()) {
            if ((p.x & 63) === x && (p.y & 63) >= y0 && (p.y & 63) <= y1) return true;
        }
        return false;
    }

    /** onGameTick: the rooms' starts and the live room time. Call after the tick's spawns, as RuneLite posts them. */
    onGameTick(roomStatus: number): void {
        const d = this.data;
        const tick = this.host.tick();
        switch (this.region) {
            case TobRegion.MAIDEN:
                if (!d.has("Starting Tick") && this.crossedLine(32, 29, 32)) {
                    d.start(tick);
                    d.add(item("Room", d.getTime(tick), { sort: 99, compareName: "30s" }));
                }
                if (roomStatus === 1) d.start(tick, true);
                this.considerCrabs = true;
                break;
            case TobRegion.BLOAT:
                if (!d.has("Starting Tick") && this.crossedLine(39, 30, 33)) d.start(tick);
                if (roomStatus === 1) d.start(tick, true);
                break;
            case TobRegion.NYLOCAS:
                if (roomStatus === 1 && d.start(tick, true)) d.add(item("Room", d.getTime(tick), { sort: 99, compareName: "Boss" }));
                for (const [index, life] of this.nylos) {
                    if (life <= 0) this.nylos.delete(index);
                    else this.nylos.set(index, life - 1);
                }
                this.waveSpawned = false;
                break;
            case TobRegion.SOTETSEG:
            case TobRegion.SOTETSEG_MAZE:
                if (roomStatus === 1 && d.start(tick, true)) d.add(item("Room", d.getTime(tick), { sort: 99, compareName: "33%" }));
                this.considerTeleport = true;
                break;
            case TobRegion.XARPUS:
                if (roomStatus === 1) d.start(tick, true);
                break;
            case TobRegion.VERZIK:
                if (roomStatus === 1 && d.start(tick, true)) d.add(item("Room", d.getTime(tick), { sort: 99, compareName: "P2" }));
                break;
            default:
                return;
        }
        if (d.shouldTrack && d.data.length > 0) d.updateTotalTime(tick);
    }

    onNpcSpawned(index: number, id: number, name: string | undefined, size: number, realTile: { x: number; y: number }): void {
        const d = this.data;
        switch (this.region) {
            case TobRegion.MAIDEN:
                if (name === "Nylocas Matomenos" && d.data.length > 0 && this.considerCrabs) {
                    this.considerCrabs = false;
                    const hidden = this.hiddenSplit();
                    if (!d.has("70s")) d.add(item("70s", this.time(), { sort: 1, hidden }));
                    else if (!d.has("50s")) d.add(item("50s", this.time(), { sort: 2, hidden, compareName: "70s" }));
                    else if (!d.has("30s")) d.add(item("30s", this.time(), { sort: 3, hidden, compareName: "50s" }));
                }
                if (name === "The Maiden of Sugadinti" && d.start(this.host.tick())) {
                    d.add(item("Room", this.time(), { sort: 99, compareName: "30s" }));
                }
                break;
            case TobRegion.NYLOCAS:
                if (NYLO_BOSS_DROPPING.has(id)) {
                    d.add(item("Boss", this.time(), { sort: 6, hidden: this.hiddenSplit(), compareName: "Cleanup" }));
                } else if (NYLO_DEMI_MELEE.has(id) && name === "Nylocas Prinkipas") {
                    this.demiCount++;
                    const n = this.demiCount;
                    d.add(item(`Demi ${n}`, this.time(), { sort: n, hidden: true, compareName: n > 1 ? `Demi ${n - 1}` : "" }));
                } else if (PILLARS.has(id)) {
                    d.start(this.host.tick());
                } else if (name !== undefined && NYLO_WAVE_NAMES.has(name)) {
                    this.nylos.set(index, NYLO_LIFE);
                    if (!this.waveSpawned && NYLO_SPAWNS.has(`${realTile.x & 63},${realTile.y & 63}`)) {
                        this.wave++;
                        this.waveSpawned = true;
                        if (this.wave === NYLO_WAVES_TOTAL) {
                            d.add(item("Waves", this.time(), { sort: 4, hidden: this.hiddenSplit(), compareName: d.has("Demi 3") ? "Demi 3" : "" }));
                        }
                    }
                }
                void size;
                break;
            case TobRegion.XARPUS:
                if (name === "Xarpus" && XARPUS_P1.has(id)) d.start(this.host.tick());
                break;
            case TobRegion.VERZIK:
                if (VERZIK_REDS.has(id) && !d.has("Reds")) d.add(item("Reds", this.time()));
                break;
        }
    }

    onNpcChanged(id: number, name: string | undefined): void {
        const d = this.data;
        switch (this.region) {
            case TobRegion.SOTETSEG:
            case TobRegion.SOTETSEG_MAZE:
                if (name === "Sotetseg" && SOTETSEG_CLICKABLE.has(id)) d.start(this.host.tick());
                break;
            case TobRegion.XARPUS:
                if (name !== "Xarpus") break;
                if (XARPUS_P1.has(id)) d.start(this.host.tick());
                else if (XARPUS_P23.has(id) && !d.has("Exhumeds")) d.add(item("Exhumeds", this.time(), { sort: 1 }));
                break;
            case TobRegion.VERZIK:
                if (VERZIK_P1.has(id)) d.start(this.host.tick());
                break;
        }
    }

    onNpcDespawned(index: number, id: number): void {
        const d = this.data;
        switch (this.region) {
            case TobRegion.NYLOCAS:
                this.nylos.delete(index);
                if (this.nylos.size === 0 && this.wave === NYLO_WAVES_TOTAL && !d.has("Cleanup")) {
                    d.add(item("Cleanup", this.time(), { sort: 5, compareName: "Waves" }));
                }
                break;
            case TobRegion.VERZIK:
                if (VERZIK_P1.has(id) && !d.has("P1")) d.add(item("P1", this.time(), { hidden: this.hiddenSplit() }));
                break;
        }
    }

    /** AnimationChanged: `npcName` is undefined for a player. */
    onAnimation(seq: number, npcName: string | undefined): void {
        const d = this.data;
        switch (this.region) {
            case TobRegion.BLOAT:
                if (npcName === "Pestilent Bloat" && seq === TOB_BLOAT_SLEEP && d.has("Starting Tick")) {
                    this.downs++;
                    d.add(item(`Down ${this.downs}`, this.time(), { sort: this.downs, hidden: true }));
                }
                break;
            case TobRegion.SOTETSEG:
            case TobRegion.SOTETSEG_MAZE:
                if (this.considerTeleport && seq === HUMAN_TELEPORT_OTHER_IMPACT) {
                    const second = d.has("66%");
                    d.add(item(second ? "33%" : "66%", this.time(), { sort: second ? 2 : 1, hidden: this.hiddenSplit() }));
                    this.considerTeleport = false;
                }
                break;
            case TobRegion.VERZIK:
                if (seq === VERZIK_PHASE2_DEATH && !d.has("P2")) d.add(item("P2", this.time(), { hidden: this.hiddenSplit() }));
                break;
        }
    }

    /** OverheadTextChanged on Xarpus: his screech. */
    onOverheadText(npcName: string | undefined): void {
        if (this.region === TobRegion.XARPUS && npcName === "Xarpus" && !this.data.has("Screech") && this.data.has("Starting Tick")) {
            this.data.add(item("Screech", this.time(), { sort: 2 }));
        }
    }

    onSplitsShownChanged(shown: boolean): void {
        this.data.updateHiddenItems(!shown);
    }

    onChatMessage(stripped: string): void {
        const region = this.region === TobRegion.SOTETSEG_MAZE ? TobRegion.SOTETSEG : this.region;
        const match = WAVE_COMPLETE.find(([r]) => r === region);
        if (!match || !match[1].test(stripped) || !this.data.has("Starting Tick")) return;
        this.data.shouldTrack = false;
        const room = this.data.find("Room");
        if (room) room.value = this.time();
        else this.data.updateTotalTime(this.host.tick());
        const s = this.host.settings();
        if (isInfobox(s.displayRoomTimes)) this.buildInfobox(match[0]);
        if (isChat(s.displayRoomTimes)) this.sendChatTimes(match[0]);
    }

    /** Each room's split names in order, for its tooltip and chat line (before "Complete"). */
    private splitNames(region: TobRegion): string[] {
        switch (region) {
            case TobRegion.MAIDEN: return ["70s", "50s", "30s"];
            case TobRegion.NYLOCAS: return ["Waves", "Cleanup", "Boss"];
            case TobRegion.SOTETSEG: return ["66%", "33%"];
            case TobRegion.XARPUS: return ["Exhumeds", "Screech"];
            case TobRegion.VERZIK: return ["P1", "Reds", "P2"];
            default: return [];
        }
    }

    /** Maiden's splits read 70% / 50% / 30% in its tooltip and chat line. */
    private splitLabel(region: TobRegion, name: string): string {
        return region === TobRegion.MAIDEN ? name.replace("s", "%") : name;
    }

    private buildInfobox(region: TobRegion): void {
        const box = ROOM_BOXES[region];
        if (!box || this.data.data.length === 0) return;
        const d = this.data;
        const room = d.findValue("Room");
        let tooltip: string;
        if (d.isException()) {
            tooltip = `Complete - ${formatTime(room)}*`;
        } else if (region === TobRegion.BLOAT) {
            const parts: string[] = [];
            if (this.host.settings().trackDowns) {
                if (this.downs === 0) parts.push("No downs");
                for (let i = 1; i <= this.downs; i++) {
                    const v = d.findValue(`Down ${i}`);
                    parts.push(`Down ${i} - ${formatTime(v)}${i > 1 ? formatDiff(v, d.findValue(`Down ${i - 1}`)) : ""}</br>`);
                }
            }
            tooltip = parts.join("") + `Complete - ${formatTime(room)}`;
        } else {
            const names = this.splitNames(region);
            const lines = names.map((n, i) => `${this.splitLabel(region, n)} - ${formatTime(d.findValue(n))}${i > 0 ? formatDiff(d.findValue(n), d.findValue(names[i - 1])) : ""}`);
            const last = names[names.length - 1];
            lines.push(`Complete - ${formatTime(room)}${last ? formatDiff(room, d.findValue(last)) : ""}`);
            tooltip = lines.join("</br>");
        }
        const existing = this.infoBoxes.findIndex((b) => b.name === box.name);
        if (existing >= 0) this.infoBoxes.splice(existing, 1);
        this.infoBoxes.push({ name: box.name, image: box.image, text: infoboxText(formatTime(room)), tooltip });
        const before = this.data.totalTime;
        this.updateTotalTimeInfoBox();
        this.roomTotals.set(box.name, (this.roomTotals.get(box.name) ?? 0) + this.data.totalTime - before);
    }

    private updateTotalTimeInfoBox(): void {
        if (!this.host.settings().displayTotalTime) {
            this.totalBox = undefined;
            return;
        }
        this.data.addRoomTimeToTotal();
        this.totalBox = this.data.totalTime > 0
            ? { name: "Total Time", image: TOTAL_TIME_IMAGE, text: infoboxText(formatTime(this.data.totalTime)), tooltip: "Challenge Time" }
            : undefined;
    }

    private sendChatTimes(region: TobRegion): void {
        const d = this.data;
        const validation = this.host.settings().roomTimeValidation;
        const roomName = { [TobRegion.MAIDEN]: "Maiden", [TobRegion.BLOAT]: "Bloat", [TobRegion.NYLOCAS]: "Nylocas", [TobRegion.SOTETSEG]: "Sotetseg", [TobRegion.XARPUS]: "Xarpus", [TobRegion.VERZIK]: "Verzik" }[region as number];
        const room = d.findValue("Room");
        if (d.isException()) {
            if (validation) this.host.sendChat(`${red(`${roomName} - Room Complete`)} - ${formatTime(room)}*`);
            return;
        }
        let last = "";
        if (region === TobRegion.BLOAT) {
            if (this.downs > 0 && this.host.settings().trackDowns) {
                const parts: string[] = [];
                for (let i = 1; i <= this.downs; i++) {
                    const v = d.findValue(`Down ${i}`);
                    parts.push(`${red(`Down ${i}`)} - ${formatTime(v)}${i > 1 ? formatDiff(v, d.findValue(`Down ${i - 1}`)) : ""}`);
                }
                this.host.sendChat(parts.join(" - "));
            }
            last = this.downs > 0 ? `Down ${this.downs}` : "";
        } else {
            const names = this.splitNames(region);
            const parts = names.map((n, i) => {
                const v = d.findValue(n);
                const diff = i > 0 ? formatDiff(v, d.findValue(names[i - 1])) : "";
                // Verzik's line puts " - " before its differences (VerzikHandler.sendChatTimes).
                return `${red(this.splitLabel(region, n))} - ${formatTime(v)}${region === TobRegion.VERZIK && diff ? ` - ${diff.trim()}` : diff}`;
            });
            if (parts.length > 0) this.host.sendChat(parts.join(" - "));
            last = names[names.length - 1] ?? "";
        }
        if (validation) {
            this.host.sendChat(`${red(`${roomName} - Room Complete`)} - ${formatTime(room)}${last ? formatDiff(room, d.findValue(last)) : ""}`);
        }
    }
}
