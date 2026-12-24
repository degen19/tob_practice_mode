const MOBILE = 601;
const HOTKEYS = 892;
const HOTKEYS_SLOT = (MOBILE << 16) | 40;
const CHAT_TOGGLE = (MOBILE << 16) | 46;
const CHATBOX_DISABLED_VARC = 1220;
/** osm_hotkey_0..4 */
const HOTKEY_VARBITS = [11534, 11535, 11536, 11537, 11538];
/** What an account that never chose any has. */
const UNCHOSEN = ["0,0,0,0,0", "22,1,25,24,3"];
/** The buttons OpenScim's phone layout has: run, special attack, prayer, spellbook, quick-prayers. */
const DEFAULT_HOTKEYS = [22, 23, 8, 9, 21];
/** The server's own varps come in over the first ticks of a login. */
const SETTLE_TICKS = 3;

/**
 * What the game's own mobile frame has and a server for the desktop client never opens: its column of hotkeys on the
 * left. The chat starts folded away; its button at the top left brings it back.
 */
export class MobileExtras {
    private ticks = -1;

    constructor(private readonly deliver: (message: any) => void) {}

    orbsOpened(): void {
        this.deliver({ type: "widget", payload: { action: "open_sub", targetUid: HOTKEYS_SLOT, groupId: HOTKEYS, type: 1 } });
        if (this.ticks < 0) this.ticks = 0;
    }

    tick(): void {
        if (this.ticks < 0 || this.ticks >= SETTLE_TICKS || ++this.ticks < SETTLE_TICKS) return;
        const client = (globalThis as any).__osrsClient;
        const vars = client?.varManager;
        if (!vars) return;
        if (UNCHOSEN.includes(HOTKEY_VARBITS.map((id) => vars.getVarbit(id)).join())) {
            HOTKEY_VARBITS.forEach((id, slot) => vars.setVarbit(id, DEFAULT_HOTKEYS[slot]));
        }
        const toggle = client.widgetManager?.getWidgetByUid(CHAT_TOGGLE);
        if (toggle && vars.getVarcInt(CHATBOX_DISABLED_VARC) !== 1) {
            client.cs2Vm?.invokeEventHandler(toggle, "onOp", { opIndex: 1, mouseX: 0, mouseY: 0 });
        }
    }
}
