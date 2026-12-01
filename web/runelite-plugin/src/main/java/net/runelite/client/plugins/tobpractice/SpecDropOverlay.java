package net.runelite.client.plugins.tobpractice;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.Player;
import net.runelite.api.Point;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayPosition;

/**
 * Spec drops as RuneLite's PlayerInfoDropOverlay draws them: the weapon's image and the damage over its hitsplat
 * background, rising from 100 to 400 above the player over 100 client cycles.
 */
class SpecDropOverlay extends Overlay
{
	static final class Drop
	{
		final int playerIdx;
		final String text;
		final BufferedImage image;
		final BufferedImage background;
		final int startCycle;

		Drop(int playerIdx, String text, BufferedImage image, BufferedImage background, int startCycle)
		{
			this.playerIdx = playerIdx;
			this.text = text;
			this.image = image;
			this.background = background;
			this.startCycle = startCycle;
		}
	}

	private static final int CYCLES = 100;
	private static final int START_HEIGHT = 100;
	private static final int END_HEIGHT = 400;

	private final Client client;
	private final TobPracticeConfig config;
	private final List<Drop> drops = new ArrayList<>();

	@Inject
	SpecDropOverlay(Client client, TobPracticeConfig config)
	{
		this.client = client;
		this.config = config;
		setPosition(OverlayPosition.DYNAMIC);
		setPriority(0.5f);
	}

	void add(Drop drop)
	{
		drops.add(drop);
	}

	void clear()
	{
		drops.clear();
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		if (drops.isEmpty())
		{
			return null;
		}
		int cycle = client.getGameCycle();
		Font font = FontManager.getRunescapeBoldFont();
		graphics.setFont(font);
		FontMetrics metrics = graphics.getFontMetrics();
		Color color = config.specDropColor();
		for (Iterator<Drop> it = drops.iterator(); it.hasNext(); )
		{
			Drop d = it.next();
			int elapsed = cycle - d.startCycle;
			if (elapsed >= CYCLES || elapsed < 0)
			{
				it.remove();
				continue;
			}
			if (!config.specDrops())
			{
				continue;
			}
			Player player = client.getTopLevelWorldView().players().byIndex(d.playerIdx);
			if (player == null)
			{
				continue;
			}
			int height = player.getLogicalHeight() + START_HEIGHT + (END_HEIGHT - START_HEIGHT) * elapsed / CYCLES;
			Point at = player.getCanvasTextLocation(graphics, d.text, height);
			if (at == null)
			{
				continue;
			}
			int textW = metrics.stringWidth(d.text);
			int imageW = d.image != null ? d.image.getWidth() : 0;
			int x = at.getX() - imageW / 2;
			int y = at.getY();
			if (d.image != null)
			{
				graphics.drawImage(d.image, x - textW / 2 - imageW / 2, y - d.image.getHeight() + metrics.getMaxDescent(), null);
			}
			int tx = x + imageW / 2;
			if (d.background != null)
			{
				graphics.drawImage(d.background, tx + textW / 2 - d.background.getWidth() / 2,
					y - metrics.getHeight() / 2 - d.background.getHeight() / 2 + metrics.getMaxDescent(), null);
			}
			graphics.setColor(Color.BLACK);
			graphics.drawString(d.text, tx + 1, y + 1);
			graphics.setColor(color);
			graphics.drawString(d.text, tx, y);
		}
		return null;
	}
}
