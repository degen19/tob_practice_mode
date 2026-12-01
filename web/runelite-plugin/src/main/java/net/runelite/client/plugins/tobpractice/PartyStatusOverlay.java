package net.runelite.client.plugins.tobpractice;

import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.Player;
import net.runelite.api.Point;
import net.runelite.client.game.SpriteManager;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.OverlayUtil;

/** Party's player status overlay, vengeance only: its icon centred on each raider who has it up. */
class PartyStatusOverlay extends Overlay
{
	/** SpriteID.SPELL_VENGEANCE_OTHER, as RuneLite's PartyStatusOverlay draws it. */
	private static final int VENGEANCE_SPRITE = 561;

	private final Client client;
	private final TobPracticePlugin plugin;
	private final TobPracticeConfig config;
	private final SpriteManager spriteManager;

	@Inject
	PartyStatusOverlay(Client client, TobPracticePlugin plugin, TobPracticeConfig config, SpriteManager spriteManager)
	{
		this.client = client;
		this.plugin = plugin;
		this.config = config;
		this.spriteManager = spriteManager;
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.UNDER_WIDGETS);
		setPriority(0.75f);
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		if (!config.statusOverlayVeng() || plugin.vengeance().isEmpty())
		{
			return null;
		}
		BufferedImage icon = spriteManager.getSprite(VENGEANCE_SPRITE, 0);
		if (icon == null)
		{
			return null;
		}
		Player local = client.getLocalPlayer();
		for (int index : plugin.vengeance())
		{
			Player player = client.getTopLevelWorldView().players().byIndex(index);
			if (player == null || (player == local && !config.statusOverlayRenderSelf()))
			{
				continue;
			}
			Point at = player.getCanvasImageLocation(icon, player.getLogicalHeight() / 2);
			if (at != null)
			{
				OverlayUtil.renderImageLocation(graphics, at, icon);
			}
		}
		return null;
	}
}
