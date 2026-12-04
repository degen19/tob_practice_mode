package net.runelite.client.plugins.tobpractice;

import java.awt.Color;
import java.awt.image.BufferedImage;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.ui.overlay.infobox.Counter;

/** A weapon's infobox: its count (or damage), its tooltip, green/red against the threshold as RuneLite's is. */
class SpecCounterBox extends Counter
{
	private final SpecCounters.Counter counter;
	private final int threshold;

	SpecCounterBox(BufferedImage image, Plugin plugin, SpecCounters.Counter counter, int threshold)
	{
		super(image, plugin, counter.count);
		this.counter = counter;
		this.threshold = threshold;
	}

	@Override
	public String getTooltip()
	{
		return SpecCounters.tooltip(counter);
	}

	@Override
	public Color getTextColor()
	{
		if (threshold > 0)
		{
			return getCount() >= threshold ? Color.GREEN : Color.RED;
		}
		return super.getTextColor();
	}
}
