package net.runelite.client.plugins.tobpractice;

import java.awt.Color;
import net.runelite.client.config.Alpha;
import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;
import net.runelite.client.config.Units;

@ConfigGroup(TobPracticeConfig.GROUP)
public interface TobPracticeConfig extends Config
{
	String GROUP = "tobpractice";

	@ConfigItem(
		keyName = "nyloDeathIndicators",
		name = "Nylo Death Indicators",
		description = "Hide a nylocas as soon as any raider throws the attack that kills it",
		position = 0
	)
	default boolean nyloDeathIndicators()
	{
		return true;
	}

	@ConfigSection(
		name = "Predicted Hits",
		description = "Each raider's thrown damage over their head, as their XP drop comes",
		position = 1
	)
	String PREDICTED_HITS = "predictedHits";

	@ConfigItem(
		keyName = "predictedHits",
		name = "Predicted Hits",
		description = "Show the damage each raider (or bot) throws over their head, before it lands",
		section = PREDICTED_HITS,
		position = 0
	)
	default boolean predictedHits()
	{
		return true;
	}

	@Range(min = 8, max = 48)
	@ConfigItem(
		keyName = "predictedHitsFontSize",
		name = "Font Size",
		description = "The size of the number (Arial)",
		section = PREDICTED_HITS,
		position = 1
	)
	default int predictedHitsFontSize()
	{
		return 18;
	}

	@Range(min = -100, max = 200)
	@Units(Units.PIXELS)
	@ConfigItem(
		keyName = "predictedHitsHeightOffset",
		name = "Height Offset",
		description = "How far above the player's head the number sits",
		section = PREDICTED_HITS,
		position = 2
	)
	default int predictedHitsHeightOffset()
	{
		return 25;
	}

	@Alpha
	@ConfigItem(
		keyName = "predictedHitsColor",
		name = "Color",
		description = "The number's colour",
		section = PREDICTED_HITS,
		position = 3
	)
	default Color predictedHitsColor()
	{
		return Color.WHITE;
	}

	@Range(min = 300, max = 6000)
	@Units(Units.MILLISECONDS)
	@ConfigItem(
		keyName = "predictedHitsDuration",
		name = "Duration",
		description = "How long the number shows; it fades over the last part",
		section = PREDICTED_HITS,
		position = 4
	)
	default int predictedHitsDuration()
	{
		return 1800;
	}

	@ConfigItem(
		keyName = "predictedHitsShowOwn",
		name = "Show Your Own",
		description = "Show your own hits too, not only your teammates'",
		section = PREDICTED_HITS,
		position = 5
	)
	default boolean predictedHitsShowOwn()
	{
		return true;
	}
}
