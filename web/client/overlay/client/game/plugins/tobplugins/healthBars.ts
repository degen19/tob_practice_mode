import type { CacheInfo } from "../../../rs/cache/CacheInfo";
import { ConfigType } from "../../../rs/cache/ConfigType";
import { IndexType } from "../../../rs/cache/IndexType";
import { ArchiveHealthBarDefinitionLoader } from "../../../rs/config/healthbar/HealthBarDefinitionLoader";
import type { OsrsClient } from "../../OsrsClient";

let scales: Map<number, number> | undefined;

/** A health bar definition's width: the scale its ratios are out of (RuneLite's getHealthScale). */
export function healthBarScale(client: OsrsClient, definitionId: number): number {
    if (!scales) {
        const cacheSystem = (client as any).cacheSystem;
        const cacheInfo = (client as any).loadedCache?.info as CacheInfo | undefined;
        if (!cacheSystem || !cacheInfo) return 0;
        const configs = cacheSystem.getIndex(IndexType.DAT2.configs);
        if (!configs.archiveExists(ConfigType.OSRS.healthBar)) return 0;
        const archive = configs.getArchive(ConfigType.OSRS.healthBar);
        const loader = new ArchiveHealthBarDefinitionLoader(cacheInfo, archive);
        const loaded = new Map<number, number>();
        for (const id of archive.fileIds as Iterable<number>) {
            try {
                const def = loader.load(id);
                if (def) loaded.set(id, def.width);
            } catch {}
        }
        scales = loaded;
    }
    return scales.get(definitionId) ?? 0;
}
