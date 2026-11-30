import { useEffect, useState, type CSSProperties } from "react";

import type { ConfigManager } from "@runelite/client/config/ConfigManager";
import { RuneLiteConfig } from "@runelite/client/config/RuneLiteConfig";
import { ExpandResizeType, GAME_FIXED_SIZE, type Dimension, type ExpandResizeTypeValue } from "./gameSizeTypes";

/**
 * The game view's box. "Keep game size" holds it at the game size whatever the window does, centred
 * in the room beside the sidebar, the rest of the window left as background; a window smaller than
 * the game size shows as much of it as fits. "Keep window size" lets it fill the window.
 */
export function gameViewportStyle(type: ExpandResizeTypeValue, size: Dimension): CSSProperties | undefined {
    if (type !== ExpandResizeType.KEEP_GAME_SIZE) return undefined;
    const width = Math.max(GAME_FIXED_SIZE.width, size.width);
    const height = Math.max(GAME_FIXED_SIZE.height, size.height);
    return {
        flex: "0 0 auto",
        width: `${width}px`,
        height: `${height}px`,
        maxWidth: "100%",
        maxHeight: "100%",
        margin: "auto",
    };
}

/** The game view's style from the Window settings, following changes to them. */
export function useGameViewportStyle(configManager: ConfigManager, mobile: boolean): CSSProperties | undefined {
    const config = configManager.getConfig(RuneLiteConfig);
    const read = () => gameViewportStyle(config.automaticResizeType(), config.gameSize());
    const [style, setStyle] = useState(read);
    useEffect(
        () =>
            configManager.addListener((event) => {
                if (event.getGroup() === RuneLiteConfig.group) setStyle(read());
            }),
        // eslint-disable-next-line react-hooks/exhaustive-deps
        [configManager, config],
    );
    return mobile ? undefined : style;
}
