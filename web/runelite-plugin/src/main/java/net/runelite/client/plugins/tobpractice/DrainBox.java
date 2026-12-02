package net.runelite.client.plugins.tobpractice;

import java.awt.Color;
import java.awt.image.BufferedImage;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.ui.overlay.infobox.InfoBox;

/** RuneLite's PercentageInfobox: the defence the raid's Dragon warhammer and Elder maul specs have taken off. */
class DrainBox extends InfoBox
{
	private final SpecCounters counters;

	DrainBox(BufferedImage image, Plugin plugin, SpecCounters counters)
	{
		super(image, plugin);
		this.counters = counters;
	}

	@Override
	public String getText()
	{
		return counters.drainText();
	}

	@Override
	public Color getTextColor()
	{
		return Color.WHITE;
	}

	@Override
	public String getTooltip()
	{
		return "Opponent defence has been reduced by " + getText() + ".";
	}
}
