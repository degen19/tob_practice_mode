package net.runelite.client.plugins.tobpractice;

import java.awt.Color;
import java.awt.image.BufferedImage;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.ui.overlay.infobox.InfoBox;
import net.runelite.client.ui.overlay.infobox.InfoBoxPriority;

/** ToB QoL's RoomInfoBox and TotalTimeInfoBox: a finished room's time (or the total), its splits in the tooltip. */
class RoomTimeInfoBox extends InfoBox
{
	private final RoomTimers.Box box;

	RoomTimeInfoBox(BufferedImage image, Plugin plugin, RoomTimers.Box box)
	{
		super(image, plugin);
		this.box = box;
		setPriority(InfoBoxPriority.LOW);
	}

	@Override
	public String getName()
	{
		return box.name;
	}

	@Override
	public String getText()
	{
		return box.text;
	}

	@Override
	public Color getTextColor()
	{
		return Color.GREEN;
	}

	@Override
	public String getTooltip()
	{
		return box.tooltip;
	}
}
