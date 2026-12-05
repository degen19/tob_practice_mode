package com.tobrecorder;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.Keybind;

@ConfigGroup(TobRecorderConfig.GROUP)
public interface TobRecorderConfig extends Config
{
	String GROUP = "tobrecorder";

	@ConfigItem(
		keyName = "autoRecord",
		name = "Auto-record raids",
		description = "Start recording when you enter a Theatre of Blood room and stop when you leave the raid",
		position = 0
	)
	default boolean autoRecord()
	{
		return true;
	}

	@ConfigItem(
		keyName = "regionIds",
		name = "ToB regions",
		description = "Comma-separated template region ids that start a recording: the ToB rooms (Maiden, Bloat, "
			+ "Nylocas, Sotetseg and its maze, Xarpus, Verzik, loot room). Once recording, the whole raid goes into one file.",
		position = 1
	)
	default String regionIds()
	{
		return "12613,13125,13122,13123,13379,12612,12611,12867";
	}

	@ConfigItem(
		keyName = "toggleHotkey",
		name = "Start/stop hotkey",
		description = "Starts recording the current instance even outside ToB, or stops the current recording. "
			+ "Either choice lasts until you leave the instance.",
		position = 2
	)
	default Keybind toggleHotkey()
	{
		return Keybind.NOT_SET;
	}

	@ConfigItem(
		keyName = "markerHotkey",
		name = "Marker hotkey",
		description = "Writes a numbered marker into the recording, to find interesting moments later",
		position = 3
	)
	default Keybind markerHotkey()
	{
		return Keybind.NOT_SET;
	}

	@ConfigItem(
		keyName = "showOverlay",
		name = "Show REC overlay",
		description = "Shows a small overlay while recording",
		position = 4
	)
	default boolean showOverlay()
	{
		return true;
	}
}
