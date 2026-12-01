package net.runelite.client.plugins.tobpractice;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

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
}
