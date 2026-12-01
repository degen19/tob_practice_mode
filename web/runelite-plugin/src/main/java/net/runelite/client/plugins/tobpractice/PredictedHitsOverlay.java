package net.runelite.client.plugins.tobpractice;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.util.Map;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.Perspective;
import net.runelite.api.Player;
import net.runelite.api.Point;
import net.runelite.api.coords.LocalPoint;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;

/** The numbers over raiders' heads, in Arial with a black shadow, fading out. */
class PredictedHitsOverlay extends Overlay
{
	private final Client client;
	private final TobPracticePlugin plugin;
	private final TobPracticeConfig config;

	@Inject
	PredictedHitsOverlay(Client client, TobPracticePlugin plugin, TobPracticeConfig config)
	{
		this.client = client;
		this.plugin = plugin;
		this.config = config;
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.ABOVE_SCENE);
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		if (!config.predictedHits())
		{
			return null;
		}
		int duration = config.predictedHitsDuration();
		long now = System.currentTimeMillis();
		Map<Integer, PredictedHits.Shown> showing = plugin.predictedHits().showing(now, duration);
		if (showing.isEmpty())
		{
			return null;
		}
		Font font = new Font("Arial", Font.PLAIN, config.predictedHitsFontSize());
		graphics.setFont(font);
		FontMetrics metrics = graphics.getFontMetrics();
		Color color = config.predictedHitsColor();
		Composite original = graphics.getComposite();
		for (Map.Entry<Integer, PredictedHits.Shown> entry : showing.entrySet())
		{
			Player player = client.getTopLevelWorldView().players().byIndex(entry.getKey());
			if (player == null)
			{
				continue;
			}
			LocalPoint local = player.getLocalLocation();
			Point head = Perspective.localToCanvas(client, local, client.getTopLevelWorldView().getPlane(), player.getLogicalHeight());
			if (head == null)
			{
				continue;
			}
			String text = String.valueOf(entry.getValue().damage);
			int x = head.getX() - metrics.stringWidth(text) / 2;
			int y = head.getY() - config.predictedHitsHeightOffset();
			float alpha = PredictedHits.alpha(now - entry.getValue().at, duration) * color.getAlpha() / 255f;
			graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.max(0f, Math.min(1f, alpha))));
			graphics.setColor(Color.BLACK);
			graphics.drawString(text, x + 1, y + 1);
			graphics.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue()));
			graphics.drawString(text, x, y);
		}
		graphics.setComposite(original);
		return null;
	}
}
