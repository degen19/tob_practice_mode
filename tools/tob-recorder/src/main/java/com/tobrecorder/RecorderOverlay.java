package com.tobrecorder;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import javax.inject.Inject;
import net.runelite.client.ui.overlay.OverlayPanel;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.components.LineComponent;

class RecorderOverlay extends OverlayPanel
{
	private final TobRecorderPlugin plugin;
	private final TobRecorderConfig config;

	@Inject
	RecorderOverlay(TobRecorderPlugin plugin, TobRecorderConfig config)
	{
		super(plugin);
		this.plugin = plugin;
		this.config = config;
		setPosition(OverlayPosition.TOP_LEFT);
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		if (!config.showOverlay() || !plugin.isRecording())
		{
			return null;
		}

		panelComponent.getChildren().add(LineComponent.builder()
			.left("REC")
			.leftColor(Color.RED)
			.right(plugin.getRecordedTicks() + " ticks")
			.build());
		if (plugin.getMarkers() > 0)
		{
			panelComponent.getChildren().add(LineComponent.builder()
				.left("Markers")
				.right(String.valueOf(plugin.getMarkers()))
				.build());
		}
		return super.render(graphics);
	}
}
