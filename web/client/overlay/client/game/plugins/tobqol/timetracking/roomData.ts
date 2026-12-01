/** ToB QoL's time tracking data (timetracking/RoomDataHandler, RoomDataItem, RoomInfoUtil, TimeDisplayType). */

export const TIME_DISPLAY_TYPES = {
    OFF: "OFF", CHAT: "CHAT", INFOBOX: "INFOBOX", LIVE_OVERLAY: "LIVE_OVERLAY", CHAT_AND_INFOBOX: "CHAT_AND_INFOBOX",
    LIVE_OVERLAY_AND_CHAT: "LIVE_OVERLAY_AND_CHAT", LIVE_OVERLAY_AND_INFOBOX: "LIVE_OVERLAY_AND_INFOBOX", ALL: "ALL",
} as const;
export type TimeDisplayType = keyof typeof TIME_DISPLAY_TYPES;
export const TIME_DISPLAY_LABELS: Record<TimeDisplayType, string> = {
    OFF: "Off", CHAT: "Chat", INFOBOX: "Infobox", LIVE_OVERLAY: "Live Overlay", CHAT_AND_INFOBOX: "Chat & Infobox",
    LIVE_OVERLAY_AND_CHAT: "Live & Chat", LIVE_OVERLAY_AND_INFOBOX: "Live & Infobox", ALL: "ALL",
};

export function isChat(t: string): boolean {
    return t === "CHAT" || t === "CHAT_AND_INFOBOX" || t === "LIVE_OVERLAY_AND_CHAT" || t === "ALL";
}

export function isInfobox(t: string): boolean {
    return t === "INFOBOX" || t === "CHAT_AND_INFOBOX" || t === "LIVE_OVERLAY_AND_INFOBOX" || t === "ALL";
}

export function isLiveOverlay(t: string): boolean {
    return t === "LIVE_OVERLAY" || t === "LIVE_OVERLAY_AND_CHAT" || t === "LIVE_OVERLAY_AND_INFOBOX" || t === "ALL";
}

const TICK_LENGTH = 600;

/** RoomInfoUtil.formatTime: m:ss.t (the first digit of the milliseconds). */
export function formatTime(ticks: number): string {
    const millis = ticks * TICK_LENGTH;
    const tenths = String(((millis % 1000) + 1000) % 1000).substring(0, 1);
    const minutes = Math.trunc(millis / 60000) % 60;
    const seconds = Math.trunc(millis / 1000) % 60;
    return `${minutes}:${String(seconds).padStart(2, "0")}.${tenths}`;
}

/** RoomInfoUtil.formatTime(current, previous): " (difference)". */
export function formatDiff(current: number, previous: number): string {
    return ` (${formatTime(current - previous)})`;
}

export type RoomDataItem = {
    name: string;
    value: number;
    /** -1 when unsorted; "Room" is 99. */
    sort: number;
    hidden: boolean;
    /** The split this one's difference is taken from ("" for none). */
    compareName: string;
    /** A start taken from the room status rather than the room's own trigger: only the room's time is trusted. */
    exception: boolean;
};

export function item(name: string, value: number, opts: Partial<Omit<RoomDataItem, "name" | "value">> = {}): RoomDataItem {
    return { name, value, sort: opts.sort ?? -1, hidden: opts.hidden ?? false, compareName: opts.compareName ?? "", exception: opts.exception ?? false };
}

export type TimeLine = { left: string; right: string };

/** RoomDataHandler: one room's splits, counted from its "Starting Tick". */
export class RoomData {
    readonly data: RoomDataItem[] = [];
    shouldTrack = false;
    totalTime = 0;

    find(name: string): RoomDataItem | undefined {
        return this.data.find((d) => d.name === name);
    }

    has(name: string): boolean {
        return this.find(name) !== undefined;
    }

    findValue(name: string): number {
        return this.find(name)?.value ?? 0;
    }

    add(entry: RoomDataItem): void {
        this.data.push(entry);
    }

    /** Starts tracking from `tick`, unless a start is already in. */
    start(tick: number, exception = false): boolean {
        if (this.has("Starting Tick")) return false;
        this.add(item("Starting Tick", tick, { hidden: true, exception }));
        this.shouldTrack = true;
        return true;
    }

    getTime(tick: number): number {
        return tick - this.findValue("Starting Tick");
    }

    updateTotalTime(tick: number): void {
        const room = this.find("Room");
        if (room) room.value = this.getTime(tick);
        else this.add(item("Room", this.getTime(tick), { sort: 99 }));
    }

    updateHiddenItems(hidden: boolean): void {
        for (const d of this.data) if (d.name !== "Starting Tick" && d.name !== "Room") d.hidden = hidden;
    }

    addRoomTimeToTotal(): void {
        const room = this.find("Room");
        if (room) this.totalTime += room.value;
    }

    isException(): boolean {
        return this.find("Starting Tick")?.exception === true;
    }

    clear(): void {
        this.data.length = 0;
        this.shouldTrack = false;
    }

    /** RoomDataHandler.preRenderRoomTimes: the live overlay's lines. */
    lines(splitDifferences: boolean): TimeLine[] {
        if (this.data.length === 0) return [{ left: "Room", right: formatTime(0) }];
        if (this.isException()) return [{ left: "Room", right: formatTime(this.findValue("Room")) + "*" }];
        const sorted = [...this.data].sort((a, b) => a.sort - b.sort);
        const out: TimeLine[] = [];
        for (const d of sorted) {
            if (d.hidden) continue;
            const hasComparable = d.compareName === "" || (this.shouldTrack && d.name === "Room") ? false : this.has(d.compareName);
            out.push({ left: d.name, right: formatTime(d.value) + (splitDifferences && hasComparable ? formatDiff(d.value, this.findValue(d.compareName)) : "") });
        }
        return out;
    }
}

/** The text of an infobox: the time up to its tenths (StringUtils.substringBefore(time, ".")). */
export function infoboxText(time: string): string {
    const dot = time.indexOf(".");
    return dot < 0 ? time : time.substring(0, dot);
}
