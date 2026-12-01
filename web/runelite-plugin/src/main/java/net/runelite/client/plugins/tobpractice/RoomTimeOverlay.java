package net.runelite.client.plugins.tobpractice;

import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import javax.inject.Inject;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.components.LineComponent;
import net.runelite.client.ui.overlay.components.PanelComponent;

/** ToB QoL's RoomTimeOverlay: the room's live time and splits, top left. */
class RoomTimeOverlay extends Overlay
{
	private final TobPracticePlugin plugin;
	private final TobPracticeConfig config;
	private final PanelComponent panelComponent = new PanelComponent();

	@Inject
	RoomTimeOverlay(TobPracticePlugin plugin, TobPracticeConfig config)
	{
		this.plugin = plugin;
		this.config = config;
		setPosition(OverlayPosition.TOP_LEFT);
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		if (!config.displayRoomTimes().isLiveOverlay() || !plugin.inRaid())
		{
			return null;
		}
		if (config.shrunkLiveTimerDesign())
		{
			graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
		}
		panelComponent.getChildren().clear();
		for (RoomData.Line line : plugin.roomTimers().data.lines(config.displayTimeSplitDifferences()))
		{
			panelComponent.getChildren().add(LineComponent.builder().left(line.left).right(line.right).build());
		}
		return panelComponent.render(graphics);
	}
}
