package net.runelite.client.plugins.tobpractice;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.util.Iterator;
import java.util.List;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.Perspective;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.OverlayUtil;

/** RuneLite's PartyPingOverlay: each ping's tile in the pinger's colour, fading out over about a second. */
class PartyPingOverlay extends Overlay
{
	private final Client client;
	private final TobPracticePlugin plugin;

	@Inject
	PartyPingOverlay(Client client, TobPracticePlugin plugin)
	{
		this.client = client;
		this.plugin = plugin;
		setPosition(OverlayPosition.DYNAMIC);
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		List<TobPracticePlugin.TilePing> pings = plugin.pendingPings();
		synchronized (pings)
		{
			for (Iterator<TobPracticePlugin.TilePing> it = pings.iterator(); it.hasNext(); )
			{
				TobPracticePlugin.TilePing ping = it.next();
				if (ping.alpha <= 0)
				{
					it.remove();
					continue;
				}
				renderPing(graphics, ping);
				long elapsed = (System.nanoTime() - ping.created) / 1_000_000L;
				ping.alpha = (int) Math.max(0, 255 - elapsed / 4);
			}
		}
		return null;
	}

	private void renderPing(Graphics2D graphics, TobPracticePlugin.TilePing ping)
	{
		LocalPoint local = LocalPoint.fromWorld(client.getTopLevelWorldView(), ping.point);
		if (local == null || ping.point.getPlane() != client.getTopLevelWorldView().getPlane())
		{
			return;
		}
		Polygon poly = Perspective.getCanvasTilePoly(client, local);
		if (poly == null)
		{
			return;
		}
		Color color = new Color(ping.color.getRed(), ping.color.getGreen(), ping.color.getBlue(), ping.alpha);
		OverlayUtil.renderPolygon(graphics, poly, color);
	}
}
