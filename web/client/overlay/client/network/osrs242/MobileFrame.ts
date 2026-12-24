type Pair = readonly [number, number];

const STRETCH = 161;
const CLASSIC = 164;
const MOBILE = 601;
const ORBS = 160;
export const MOBILE_ORBS = 897;

/** toplevel_osrs_stretch (161) component -> its toplevel_osm (601) namesake. */
const STRETCH_TO_MOBILE: readonly Pair[] = [
    [0, 0], [1, 4], [2, 5], [3, 6], [4, 9], [5, 13], [6, 12], [7, 8], [8, 14], [9, 15], [10, 16], [11, 10],
    [12, 11], [13, 17], [14, 18], [15, 26], [16, 27], [17, 28], [18, 29], [19, 30], [20, 24], [21, 25],
    [22, 31], [30, 34], [31, 35], [33, 37], [34, 20], [35, 131], [36, 133], [37, 132], [38, 113], [43, 74],
    [44, 76], [45, 75], [46, 44], [47, 77], [48, 72], [49, 73], [50, 81], [51, 83], [52, 82], [53, 45],
    [54, 84], [55, 79], [56, 80], [59, 101], [60, 71], [61, 102], [62, 97], [63, 98], [64, 99], [65, 100],
    [66, 108], [67, 78], [68, 109], [69, 104], [70, 105], [71, 106], [72, 107], [73, 111], [74, 114], [75, 115],
    [76, 116], [77, 117], [78, 118], [79, 119], [80, 120], [81, 121], [82, 122], [83, 123], [84, 124],
    [85, 125], [86, 126], [87, 127], [88, 128], [89, 129], [90, 130], [91, 1], [92, 3], [93, 21], [94, 23],
    [95, 22], [96, 49], [98, 134],
];
/** toplevel_pre_eoc (164) component -> its toplevel_osm (601) namesake. */
const CLASSIC_TO_MOBILE: readonly Pair[] = [
    [0, 0], [1, 4], [2, 5], [3, 6], [4, 9], [5, 13], [6, 12], [7, 8], [8, 14], [9, 15], [10, 16], [11, 10],
    [12, 11], [13, 17], [14, 18], [15, 26], [16, 27], [17, 28], [18, 29], [19, 30], [20, 24], [21, 25],
    [22, 31], [30, 34], [31, 35], [33, 37], [34, 44], [35, 45], [38, 74], [39, 76], [40, 75], [41, 77],
    [42, 72], [43, 73], [44, 81], [45, 83], [46, 82], [47, 84], [48, 79], [49, 80], [52, 101], [53, 71],
    [54, 102], [55, 97], [56, 98], [57, 99], [58, 100], [59, 108], [60, 78], [61, 109], [62, 104], [63, 105],
    [64, 106], [65, 107], [66, 20], [67, 131], [68, 133], [69, 132], [70, 113], [71, 114], [72, 115], [73, 116],
    [74, 117], [75, 118], [76, 119], [77, 120], [78, 121], [79, 122], [80, 123], [81, 124], [82, 125],
    [83, 126], [84, 127], [85, 128], [86, 129], [87, 130], [88, 1], [89, 3], [90, 21], [91, 23], [92, 22],
    [93, 49], [96, 111], [97, 134],
];
/** toplevel_pre_eoc (164) component -> its toplevel_osrs_stretch (161) namesake. */
const CLASSIC_TO_STRETCH: readonly Pair[] = [
    [0, 0], [1, 1], [2, 2], [3, 3], [4, 4], [5, 5], [6, 6], [7, 7], [8, 8], [9, 9], [10, 10], [11, 11],
    [12, 12], [13, 13], [14, 14], [15, 15], [16, 16], [17, 17], [18, 18], [19, 19], [20, 20], [21, 21],
    [22, 22], [23, 23], [24, 24], [25, 25], [26, 26], [27, 27], [28, 28], [30, 30], [31, 31], [33, 33],
    [34, 46], [35, 53], [38, 43], [39, 44], [40, 45], [41, 47], [42, 48], [43, 49], [44, 50], [45, 51],
    [46, 52], [47, 54], [48, 55], [49, 56], [52, 59], [53, 60], [54, 61], [55, 62], [56, 63], [57, 64],
    [58, 65], [59, 66], [60, 67], [61, 68], [62, 69], [63, 70], [64, 71], [65, 72], [66, 34], [67, 35],
    [68, 36], [69, 37], [70, 38], [71, 74], [72, 75], [73, 76], [74, 77], [75, 78], [76, 79], [77, 80],
    [78, 81], [79, 82], [80, 83], [81, 84], [82, 85], [83, 86], [84, 87], [85, 88], [86, 89], [87, 90],
    [88, 91], [89, 92], [90, 93], [91, 94], [92, 95], [93, 96], [96, 73], [97, 98],
];
/** orbs (160) component -> its orbs_osm (897) namesake. */
const ORBS_TO_MOBILE: readonly Pair[] = [
    [0, 0], [1, 1], [2, 44], [3, 45], [4, 46], [5, 47], [6, 2], [7, 3], [8, 4], [9, 5], [10, 6], [11, 7],
    [12, 8], [13, 9], [14, 10], [15, 11], [16, 12], [17, 13], [18, 14], [19, 15], [20, 16], [21, 17], [22, 18],
    [23, 19], [25, 21], [26, 22], [27, 23], [28, 24], [29, 25], [30, 26], [31, 27], [33, 29], [34, 30],
    [35, 31], [36, 32], [37, 33], [38, 34], [39, 35], [41, 37], [42, 38], [43, 39], [44, 40], [46, 41],
    [47, 42], [48, 43], [49, 48], [50, 51], [52, 52], [53, 54], [54, 49], [55, 50],
];

const uid = (group: number, child: number): number => (group << 16) | child;
const table = (from: number, to: number, pairs: readonly Pair[]): Map<number, number> =>
    new Map(pairs.map(([a, b]) => [uid(from, a), uid(to, b)]));
const inverse = (map: Map<number, number>): Map<number, number> => new Map([...map].map(([a, b]) => [b, a]));

const TO_MOBILE: Readonly<Record<number, Map<number, number>>> = {
    [STRETCH]: table(STRETCH, MOBILE, STRETCH_TO_MOBILE),
    [CLASSIC]: table(CLASSIC, MOBILE, CLASSIC_TO_MOBILE),
};
const ORBS_MAP = table(ORBS, MOBILE_ORBS, ORBS_TO_MOBILE);
const ORBS_BACK = inverse(ORBS_MAP);
const STANDARD_TARGET = table(CLASSIC, STRETCH, CLASSIC_TO_STRETCH);
const SUB_ACTIONS = new Set(["open_sub", "close_sub"]);

/**
 * Phones get the game's own mobile gameframe (toplevel_osm, with its orbs) while the server keeps serving the desktop
 * one it knows: what it says about a desktop component goes to the mobile one of the same name, and a tap on a mobile
 * component goes back as the desktop one. The server never learns of it, so it needs no change.
 */
export class MobileFrame {
    private root = STRETCH;

    constructor(private active: boolean) {}

    /** The layout the player's device wants now; the root to show for it, if that changes what's shown. */
    setActive(active: boolean): number | undefined {
        if (active === this.active || !(this.root in TO_MOBILE)) return undefined;
        this.active = active;
        return active ? MOBILE : this.root;
    }

    /** A widget message from the server, as this layout's client takes it. */
    inbound(payload: any): any {
        if (payload.action === "set_root") {
            this.root = payload.groupId;
            return this.on ? { ...payload, groupId: MOBILE } : payload;
        }
        if (!this.on) return payload;
        if (SUB_ACTIONS.has(payload.action)) {
            // TSPS keeps its mounts by the 161 component, and finds the mobile one itself.
            const targetUid = STANDARD_TARGET.get(payload.targetUid) ?? payload.targetUid;
            const groupId = payload.groupId === ORBS ? MOBILE_ORBS : payload.groupId;
            return payload.action === "open_sub" ? { ...payload, targetUid, groupId } : { ...payload, targetUid };
        }
        if (payload.action === "run_script" && Array.isArray(payload.args)) {
            return { ...payload, args: payload.args.map((a: unknown) => (typeof a === "number" ? this.toMobile(a) : a)) };
        }
        return typeof payload.uid === "number" ? { ...payload, uid: this.toMobile(payload.uid) } : payload;
    }

    /** The component the server knows a tapped one as. */
    toServer(component: number): number {
        if (!this.on) return component;
        return ORBS_BACK.get(component) ?? BACK[this.root].get(component) ?? component;
    }

    private get on(): boolean {
        return this.active && this.root in TO_MOBILE;
    }

    private toMobile(component: number): number {
        return ORBS_MAP.get(component) ?? TO_MOBILE[this.root].get(component) ?? component;
    }
}

const BACK: Readonly<Record<number, Map<number, number>>> = {
    [STRETCH]: inverse(TO_MOBILE[STRETCH]),
    [CLASSIC]: inverse(TO_MOBILE[CLASSIC]),
};
