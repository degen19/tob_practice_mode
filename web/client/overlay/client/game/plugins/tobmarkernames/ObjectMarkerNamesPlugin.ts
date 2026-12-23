import type { ConfigChanged } from "@runelite/api/events";
import { ConfigManager } from "@runelite/client/config/ConfigManager";
import { ChatboxPanelManager } from "@runelite/client/game/chatbox/ChatboxPanelManager";
import { Plugin, type PluginClass, type PluginDescriptor } from "@runelite/client/plugins/Plugin";
import { CLIENT_TOKEN, inject } from "@runelite/client/plugins/PluginInjector";
import { PluginManager } from "@runelite/client/plugins/PluginManager";
import { MenuTargetType } from "../../../rs/MenuEntry";
import type { SimpleMenuEntry } from "../../../ui/menu/MenuEngine";
import type { MenuTransformContext } from "../../../ui/menu/menuTransforms";
import { ClientState } from "../../ClientState";
import type { OsrsClient } from "../../OsrsClient";
import type { SceneLoc } from "../../scene/SceneGeometry";
import type { WidgetOverlay } from "../ClientPluginManager";
import { OBJECT_MARKERS_KEY, UNMARK, type MarkedObject, type ObjectMarkers, type ObjectPoint } from "./objectMarkers";
import { ObjectMarkerNamesConfig } from "./ObjectMarkerNamesConfig";
import { ObjectMarkerNamesOverlay } from "./ObjectMarkerNamesOverlay";
import { LABEL_KEY_PREFIX, parseLabels, sameMarker, serializeLabels, type MarkerLabel } from "./markerLabels";

const GROUP = ObjectMarkerNamesConfig.group;
export const LABEL_OPTION = "Mark label";

/** Labels on Object Markers: a label set from the marker's Shift menu, else the object's name. */
export class ObjectMarkerNamesPlugin extends Plugin {
    static descriptor: PluginDescriptor = {
        name: "Object Marker Names",
        description: "Shows a name label on each Object Marker",
        tags: ["overlay", "objects", "mark", "marker", "label", "name", "tob"],
        enabledByDefault: false,
        configKey: "objectmarkernamesplugin",
    };

    static config = ObjectMarkerNamesConfig;

    private readonly configManager = inject(ConfigManager);
    private readonly chatboxPanelManager = inject(ChatboxPanelManager);
    readonly config = this.configManager.getConfig(ObjectMarkerNamesConfig);
    private readonly osrsClient: OsrsClient;
    private pluginManager?: PluginManager;
    readonly labels = new Map<number, MarkerLabel[]>();
    readonly widgetOverlay: WidgetOverlay;

    constructor(osrsClient?: OsrsClient) {
        super();
        this.osrsClient = osrsClient ?? inject<OsrsClient>(CLIENT_TOKEN);
        try {
            this.pluginManager = inject(PluginManager);
        } catch {
            this.pluginManager = undefined;
        }
        this.widgetOverlay = new ObjectMarkerNamesOverlay(this);
    }

    protected async startUp(): Promise<void> {
        this.loadLabels();
    }

    protected async shutDown(): Promise<void> {
        this.labels.clear();
    }

    onConfigChanged(event: ConfigChanged): void {
        if (event.getGroup() === GROUP && String(event.getKey() ?? "").startsWith(LABEL_KEY_PREFIX)) this.loadLabels();
    }

    private markers(): ObjectMarkers | undefined {
        const markers = this.pluginManager?.getPlugins().find((p) => (p.constructor as PluginClass).descriptor.configKey === OBJECT_MARKERS_KEY) as unknown as ObjectMarkers | undefined;
        return markers?.isStarted() ? markers : undefined;
    }

    private loadLabels(): void {
        this.labels.clear();
        for (const full of this.configManager.getConfigurationKeys(`${GROUP}.${LABEL_KEY_PREFIX}`)) {
            const key = full.slice(GROUP.length + 1);
            const regionId = Number(key.slice(LABEL_KEY_PREFIX.length));
            if (!Number.isInteger(regionId)) continue;
            const labels = parseLabels(this.configManager.getConfiguration(GROUP, key));
            if (labels.length > 0) this.labels.set(regionId, labels);
        }
    }

    labelOf(point: ObjectPoint): string | undefined {
        return this.labels.get(point.regionId)?.find((l) => sameMarker(l, point))?.label;
    }

    setLabel(point: ObjectPoint, label: string): void {
        const kept = (this.labels.get(point.regionId) ?? []).filter((l) => !sameMarker(l, point));
        if (label !== "") kept.push({ id: point.id, regionX: point.regionX, regionY: point.regionY, z: point.z, label });
        if (kept.length === 0) {
            this.labels.delete(point.regionId);
            this.configManager.unsetConfiguration(GROUP, LABEL_KEY_PREFIX + point.regionId);
        } else {
            this.labels.set(point.regionId, kept);
            this.configManager.setConfiguration(GROUP, LABEL_KEY_PREFIX + point.regionId, serializeLabels(kept));
        }
    }

    textFor(object: MarkedObject): string | undefined {
        const own = this.labelOf(object.point);
        if (own) return own;
        if (!this.config.showObjectNames()) return undefined;
        return object.point.name || undefined;
    }

    /** Where each drawn marker's label goes this frame: the centre of its footprint, at ground height. */
    labelPositions(): { text: string; x: number; y: number; color: number }[] {
        const markers = this.markers();
        const geom = this.osrsClient.sceneGeometry;
        if (!this.isStarted() || !markers || !geom || !markers.isLoggedIn()) return [];
        const out: { text: string; x: number; y: number; color: number }[] = [];
        for (const object of markers.objects) {
            if (!markers.shouldDraw(object)) continue;
            const text = this.textFor(object);
            if (!text) continue;
            const { loc } = object;
            const [sx, sy] = this.footprint(markers, loc);
            const cx = loc.tileX + sx / 2, cy = loc.tileY + sy / 2;
            const p = geom.worldToScreen(cx, geom.tileHeight(cx, cy, loc.plane), cy);
            if (!p) continue;
            const color = this.config.useMarkerColor() ? markers.borderColor(object) : Number(this.config.labelColor());
            out.push({ text, x: p[0], y: p[1], color: color & 0xffffff });
        }
        return out;
    }

    private footprint(markers: ObjectMarkers, loc: SceneLoc): [number, number] {
        if (loc.shape < 9 || loc.shape > 21) return [1, 1];
        const type = markers.locType(loc.id);
        let sx = Math.max(1, type?.sizeX ?? 1), sy = Math.max(1, type?.sizeY ?? 1);
        if (loc.rotation === 1 || loc.rotation === 3) [sx, sy] = [sy, sx];
        return [sx, sy];
    }

    /** "Mark label" right under Object Markers' "Unmark object". */
    transformMenuEntries(entries: SimpleMenuEntry[], context: MenuTransformContext): SimpleMenuEntry[] {
        if (!this.isStarted() || context.surface !== "world" || !ClientState.isShiftPressed()) return entries;
        const markers = this.markers();
        if (!markers) return entries;
        const unmark = entries.findIndex((e) => e.option === UNMARK);
        if (unmark < 0) return entries;
        const examine = entries.slice(unmark).find((e) =>
            e.targetType === MenuTargetType.LOC && String(e.option).toLowerCase() === "examine");
        const object = examine && this.markedObjectFor(markers, examine);
        if (!object) return entries;
        const label: SimpleMenuEntry = {
            option: LABEL_OPTION,
            target: String(entries[unmark].target ?? ""),
            targetType: MenuTargetType.NONE,
            onClick: () => this.promptLabel(object.point),
        };
        const out = entries.slice();
        out.splice(unmark + 1, 0, label);
        return out;
    }

    /** The object Object Markers' own menu names (the nearest loc of the Examine entry's id), if it is marked. */
    private markedObjectFor(markers: ObjectMarkers, entry: SimpleMenuEntry): MarkedObject | undefined {
        const geom = this.osrsClient.sceneGeometry;
        if (!geom || typeof entry.targetId !== "number" || typeof entry.mapX !== "number" || typeof entry.mapY !== "number") return undefined;
        const x = ClientState.baseX + entry.mapX;
        const y = ClientState.baseY + entry.mapY;
        const plane = markers.playerPlane();
        let nearest: SceneLoc | undefined;
        let nearestDistance = Infinity;
        for (let dx = -5; dx <= 5; dx++) {
            for (let dy = -5; dy <= 5; dy++) {
                for (const loc of geom.locsAtTile(x + dx, y + dy, plane)) {
                    const distance = Math.max(Math.abs(dx), Math.abs(dy));
                    if (loc.id === entry.targetId && distance < nearestDistance) {
                        nearest = loc;
                        nearestDistance = distance;
                    }
                }
            }
        }
        if (!nearest) return undefined;
        const loc = nearest;
        return markers.objects.find((o) => o.loc.id === loc.id && o.loc.tileX === loc.tileX && o.loc.tileY === loc.tileY
            && o.loc.plane === loc.plane && o.loc.shape === loc.shape);
    }

    private promptLabel(point: ObjectPoint): void {
        this.chatboxPanelManager.openTextInput("Object label")
            .value(this.labelOf(point) ?? "")
            .onDone((input: string) => this.setLabel(point, input.trim()))
            .build();
    }
}
