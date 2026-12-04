package net.runelite.client.plugins.tobpractice;

import java.awt.Color;
import net.runelite.client.config.Alpha;
import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Keybind;
import net.runelite.client.config.Notification;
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

	@ConfigSection(
		name = "Special Attack Counter",
		description = "Every raider's specs on the boss, as RuneLite's Special Attack Counter shows them",
		position = 2
	)
	String SPEC_COUNTER = "specCounter";

	@ConfigItem(
		keyName = "specCounter",
		name = "Infobox",
		description = "An infobox per weapon counting every raider's special attacks<br>* While this or Spec drops is on, RuneLite's own Special Attack Counter's infoboxes and drops are hidden: it only sees yours",
		section = SPEC_COUNTER,
		position = 0
	)
	default boolean specCounter()
	{
		return true;
	}

	@ConfigItem(
		keyName = "defenceDrainInfobox",
		name = "Show defence drain infobox",
		description = "If infoboxes are enabled, adds a defence drain percentage infobox for Dragon warhammer and Elder maul.",
		section = SPEC_COUNTER,
		position = 1
	)
	default boolean defenceDrainInfobox()
	{
		return true;
	}

	@ConfigItem(
		keyName = "specDrops",
		name = "Spec drops",
		description = "Draws an overlay over the player when a special attack hits.",
		section = SPEC_COUNTER,
		position = 2
	)
	default boolean specDrops()
	{
		return true;
	}

	@ConfigItem(
		keyName = "specDropMisses",
		name = "Spec drop misses",
		description = "Draws an overlay over the player when a special attack misses.",
		section = SPEC_COUNTER,
		position = 3
	)
	default boolean specDropMisses()
	{
		return false;
	}

	@ConfigItem(
		keyName = "thresholdNotification",
		name = "Threshold notifications",
		description = "Sends a notification when a special attack counter reaches its threshold.",
		section = SPEC_COUNTER,
		position = 5
	)
	default Notification thresholdNotification()
	{
		return Notification.OFF;
	}

	@ConfigItem(
		keyName = "specDropColor",
		name = "Spec drop color",
		description = "Text color for spec drops.",
		section = SPEC_COUNTER,
		position = 4
	)
	default Color specDropColor()
	{
		return Color.WHITE;
	}

	@ConfigItem(keyName = "dragonWarhammerThreshold", name = "Dragon warhammer", description = "Threshold for Dragon warhammer (0 to disable).", section = SPEC_COUNTER, position = 10)
	default int dragonWarhammerThreshold()
	{
		return 0;
	}

	@ConfigItem(keyName = "elderMaulThreshold", name = "Elder maul", description = "Threshold for Elder maul (0 to disable).", section = SPEC_COUNTER, position = 15)
	default int elderMaulThreshold()
	{
		return 0;
	}

	@ConfigItem(keyName = "arclightThreshold", name = "Arclight", description = "Threshold for Arclight (0 to disable).", section = SPEC_COUNTER, position = 20)
	default int arclightThreshold()
	{
		return 0;
	}

	@ConfigItem(keyName = "darklightThreshold", name = "Darklight", description = "Threshold for Darklight (0 to disable).", section = SPEC_COUNTER, position = 30)
	default int darklightThreshold()
	{
		return 0;
	}

	@ConfigItem(keyName = "emberlightThreshold", name = "Emberlight", description = "Threshold for Emberlight (0 to disable).", section = SPEC_COUNTER, position = 31)
	default int emberlightThreshold()
	{
		return 0;
	}

	@ConfigItem(keyName = "bandosGodswordThreshold", name = "Bandos godsword", description = "Threshold for Bandos godsword (0 to disable).", section = SPEC_COUNTER, position = 40)
	default int bandosGodswordThreshold()
	{
		return 0;
	}

	@ConfigItem(keyName = "bulwarkThreshold", name = "Dinh's bulwark", description = "Threshold for Dinh's bulwark (0 to disable).", section = SPEC_COUNTER, position = 50)
	default int bulwarkThreshold()
	{
		return 0;
	}

	@ConfigItem(keyName = "ayakThreshold", name = "Eye of Ayak", description = "Threshold for Eye of Ayak (0 to disable).", section = SPEC_COUNTER, position = 60)
	default int ayakThreshold()
	{
		return 0;
	}

	@ConfigSection(
		name = "Party",
		description = "RuneLite's Party vengeance icon and tile pings for every raider, without a party",
		position = 3
	)
	String PARTY_STATUS = "partyStatus";

	@ConfigItem(
		keyName = "pings",
		name = "Pings",
		description = "Enables raid pings (turn off RuneLite's Party pings in the raid, they only reach your party).<br>To ping, hold the ping hotkey down and click on the tile you want to ping.",
		section = PARTY_STATUS,
		position = 2
	)
	default boolean pings()
	{
		return true;
	}

	@ConfigItem(
		keyName = "pingSounds",
		name = "Sound on ping",
		description = "Enables sound notification on raid ping.",
		section = PARTY_STATUS,
		position = 3
	)
	default boolean pingSounds()
	{
		return true;
	}

	@ConfigItem(
		keyName = "pingHotkey",
		name = "Ping hotkey",
		description = "Key to hold to send a tile ping.<br>To ping, hold the ping hotkey down and click on the tile you want to ping.",
		section = PARTY_STATUS,
		position = 4
	)
	default Keybind pingHotkey()
	{
		return Keybind.NOT_SET;
	}

	@ConfigItem(
		keyName = "statusOverlayVeng",
		name = "Show vengeance",
		description = "Show vengeance status (active/inactive) of raiders on the player model (turn off RuneLite's Party one in the raid, it only sees your party)",
		section = PARTY_STATUS,
		position = 0
	)
	default boolean statusOverlayVeng()
	{
		return true;
	}

	@ConfigItem(
		keyName = "statusOverlayRenderSelf",
		name = "Show on self",
		description = "Show above activated status overlays on your local player.",
		section = PARTY_STATUS,
		position = 1
	)
	default boolean statusOverlayRenderSelf()
	{
		return true;
	}

	@ConfigSection(
		name = "Room Timers",
		description = "ToB QoL's room times and splits, started over by the server's Restart room",
		position = 4
	)
	String ROOM_TIMERS = "roomTimers";

	@ConfigItem(
		keyName = "displayRoomTimes",
		name = "Display Room Times",
		description = "- Display live time for each room's boss<br>* While on, ToB QoL's own room times are hidden, so they don't show twice<br>* Please note that this will not show splits on rooms that reveal mechanics until the room has ended (Bloat downs)",
		section = ROOM_TIMERS,
		position = 0
	)
	default TimeDisplayType displayRoomTimes()
	{
		return TimeDisplayType.OFF;
	}

	@ConfigItem(
		keyName = "displayTimeSplits",
		name = "Display Splits",
		description = "- Displays the splits in the room where tracked<br>- Example: [50s - 1:02.4]",
		section = ROOM_TIMERS,
		position = 1
	)
	default boolean displayTimeSplits()
	{
		return true;
	}

	@ConfigItem(
		keyName = "displayTimeSplitDifferences",
		name = "Display Split Differences",
		description = "- Displays the difference in time between each split<br>- Example: [50s - 1:02.4 (0:24.6)]",
		section = ROOM_TIMERS,
		position = 2
	)
	default boolean displayTimeSplitDifferences()
	{
		return false;
	}

	@ConfigItem(
		keyName = "roomTimeValidation",
		name = "Validate Room Completion",
		description = "- Displays the room completion time that the plugin tracks independently to validate plugin timing",
		section = ROOM_TIMERS,
		position = 3
	)
	default boolean roomTimeValidation()
	{
		return false;
	}

	@ConfigItem(
		keyName = "shrunkLiveTimerDesign",
		name = "Shrunk Live Timer Size",
		description = "- Live timer overlay with Plain San Serif at a font size of 11 to minimize the overlay size",
		section = ROOM_TIMERS,
		position = 4
	)
	default boolean shrunkLiveTimerDesign()
	{
		return false;
	}

	@ConfigItem(
		keyName = "displayTotalTime",
		name = "Display Total Time",
		description = "- Display an infobox showing the cumulative time of all completed rooms",
		section = ROOM_TIMERS,
		position = 5
	)
	default boolean displayTotalTime()
	{
		return false;
	}

	@ConfigItem(
		keyName = "trackDowns",
		name = "Track Bloat Downs",
		description = "- Track the Bloat downs in chat/tooltip after room completion<br>* Must have the Chat/Infobox Data Tracking enabled",
		section = ROOM_TIMERS,
		position = 6
	)
	default boolean trackDowns()
	{
		return false;
	}
}
