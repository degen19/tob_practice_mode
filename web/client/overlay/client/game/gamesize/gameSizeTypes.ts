/** RuneLite's ExpandResizeType: the names are what a RuneLite profile stores. */
export const ExpandResizeType = {
    KEEP_WINDOW_SIZE: "KEEP_WINDOW_SIZE",
    KEEP_GAME_SIZE: "KEEP_GAME_SIZE",
} as const;
export type ExpandResizeTypeValue = (typeof ExpandResizeType)[keyof typeof ExpandResizeType];
export const EXPAND_RESIZE_LABELS: Record<ExpandResizeTypeValue, string> = {
    KEEP_WINDOW_SIZE: "Keep window size",
    KEEP_GAME_SIZE: "Keep game size",
};

export type Dimension = { width: number; height: number };

/** RuneLite's Constants.GAME_FIXED_SIZE: the default game size, and the smallest the client draws. */
export const GAME_FIXED_SIZE: Dimension = { width: 765, height: 503 };
const MAX_SIDE = 16384;

/** A RuneLite Dimension as ConfigManager stores it: "765x503". */
export function parseDimension(raw: string): Dimension | undefined {
    const match = /^\s*(\d+)\s*x\s*(\d+)\s*$/.exec(raw);
    if (!match) return undefined;
    const width = Number(match[1]);
    const height = Number(match[2]);
    if (width < 1 || height < 1 || width > MAX_SIDE || height > MAX_SIDE) return undefined;
    return { width, height };
}

export function formatDimension(size: Dimension): string {
    return `${size.width}x${size.height}`;
}
