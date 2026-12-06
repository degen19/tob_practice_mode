import { ConfigManager } from "@runelite/client/config/ConfigManager";
import { Plugin, type PluginDescriptor } from "@runelite/client/plugins/Plugin";
import { inject } from "@runelite/client/plugins/PluginInjector";
import { AntiDragConfig } from "./AntiDragConfig";

/** The inventory, the bank and the bank's inventory: where RuneLite's Anti Drag lengthens the drag delay. */
const GROUPS = new Set([149, 12, 15]);

/**
 * RuneLite's Anti Drag: an item has to be held for the configured drag delay before it starts moving, so a quick
 * click never drags it. Always on by default; otherwise only while Shift is held. Holding Control can turn it off.
 */
export class AntiDragPlugin extends Plugin {
    static descriptor: PluginDescriptor = {
        name: "Anti Drag",
        description: "Prevent dragging an item for a specified delay",
        tags: ["antidrag", "delay", "inventory", "items"],
        enabledByDefault: true,
        configKey: "antidragplugin",
    };

    static config = AntiDragConfig;
    readonly config = inject(ConfigManager).getConfig(AntiDragConfig);
    private shift = false;
    private ctrl = false;
    private readonly keys = (e: KeyboardEvent) => {
        this.shift = e.shiftKey;
        this.ctrl = e.ctrlKey;
    };

    protected async startUp(): Promise<void> {
        window.addEventListener("keydown", this.keys, true);
        window.addEventListener("keyup", this.keys, true);
        (globalThis as any).__tobAntiDrag = (widget: any) => this.delayFor(widget);
    }

    protected async shutDown(): Promise<void> {
        window.removeEventListener("keydown", this.keys, true);
        window.removeEventListener("keyup", this.keys, true);
        delete (globalThis as any).__tobAntiDrag;
    }

    /** The drag delay, in 20ms client cycles, for a widget about to be dragged (0: the widget's own). */
    delayFor(widget: any): number {
        const uid = Number(widget?.parentUid ?? -1) !== -1 ? widget.parentUid : widget?.uid;
        if (!GROUPS.has((Number(uid) >>> 16) & 0xffff)) return 0;
        if (this.config.disableOnCtrl() === true && this.ctrl) return 0;
        if (this.config.alwaysOn() !== true && !this.shift) return 0;
        return Number(this.config.dragDelay()) | 0;
    }
}
