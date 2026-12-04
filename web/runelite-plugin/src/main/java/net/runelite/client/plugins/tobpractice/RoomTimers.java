package net.runelite.client.plugins.tobpractice;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * ToB QoL's time tracking (its room handlers, RoomDataHandler, RoomInfoBox), as the browser's port has it: each
 * room's live time and splits, from the room's start trigger to its "Wave '...' complete!" message, with infoboxes
 * and chat lines at the end. A start known only from the room status is marked `*`: just the room's time. Unlike the
 * Hub plugin, a room that starts over on the practice server (tob_room_attempt) drops that attempt: {@link #restartRoom}.
 */
class RoomTimers
{
	static final int MAIDEN = 12613;
	static final int BLOAT = 13125;
	static final int NYLOCAS = 13122;
	static final int SOTETSEG = 13123;
	static final int SOTETSEG_MAZE = 13379;
	static final int XARPUS = 12612;
	static final int VERZIK = 12611;
	static final Set<Integer> REGIONS = Set.of(MAIDEN, BLOAT, NYLOCAS, SOTETSEG, SOTETSEG_MAZE, XARPUS, VERZIK);

	/** NpcID.TOB_NYLOCAS_SUPPORT{_STORY,,_HARD}. */
	private static final Set<Integer> PILLARS = Set.of(10790, 8358, 10811);
	/** NpcID.NYLOCAS_BOSS_SPAWNING{_STORY,,_HARD}. */
	private static final Set<Integer> NYLO_BOSS_DROPPING = Set.of(10786, 8354, 10807);
	/** NpcID.NYLOCAS_MINIBOSS_MELEE_HARD. */
	private static final int NYLO_DEMI_MELEE = 10804;
	/** NpcID.TOB_SOTETSEG_COMBAT{_STORY,,_HARD}. */
	private static final Set<Integer> SOTETSEG_CLICKABLE = Set.of(10865, 8388, 10868);
	/** NpcID.TOB_XARPUS_FEEDING{_STORY,,_HARD}. */
	private static final Set<Integer> XARPUS_P1 = Set.of(10767, 8339, 10771);
	/** NpcID.TOB_XARPUS_COMBAT{_STORY,,_HARD}. */
	private static final Set<Integer> XARPUS_P23 = Set.of(10768, 8340, 10772);
	/** NpcID.VERZIK_PHASE1{_STORY,,_HARD}. */
	private static final Set<Integer> VERZIK_P1 = Set.of(10831, 8370, 10848);
	/** NpcID.TOB_VERZIK_PHASE2_BLOODNYLOCAS{_STORY,,_HARD}. */
	private static final Set<Integer> VERZIK_REDS = Set.of(10845, 8385, 10862);
	/** AnimationID.TOB_BLOAT_SLEEP, HUMAN_TELEPORT_OTHER_IMPACT, VERZIK_PHASE2_DEATH. */
	private static final int BLOAT_SLEEP = 8082;
	private static final int TELEPORT_OTHER_IMPACT = 1816;
	private static final int VERZIK_P2_DEATH = 8118;

	private static final Set<String> NYLO_WAVE_NAMES = Set.of("Nylocas Ischyros", "Nylocas Toxobolos", "Nylocas Hagios");
	private static final int NYLO_WAVES_TOTAL = 31;
	private static final int NYLO_LIFE = 52;
	/** NylocasConstants.NYLOCAS_VALID_SPAWNS: the lane tiles (region-local), big and small. */
	private static final Set<String> NYLO_SPAWNS = Set.of("17,24", "17,25", "18,24", "18,25", "31,9", "31,10", "32,9", "32,10",
		"46,24", "46,25", "47,24", "47,25");

	/** ItemID.WATCH, the total time infobox's image. */
	static final int TOTAL_TIME_IMAGE = 2575;

	static final class Box
	{
		final String name;
		final int image;
		final String text;
		final String tooltip;

		Box(String name, int image, String text, String tooltip)
		{
			this.name = name;
			this.image = image;
			this.text = text;
			this.tooltip = tooltip;
		}
	}

	interface Settings
	{
		TimeDisplayType displayRoomTimes();

		boolean displayTimeSplits();

		boolean roomTimeValidation();

		boolean displayTotalTime();

		boolean trackDowns();
	}

	interface Host
	{
		int tick();

		Settings settings();

		/** Every loaded player's real tile (the instance's template coordinates), as {x, y}. */
		Iterable<int[]> playerRealTiles();

		/** A finished line in ChatMessageBuilder's terms: red label parts and normal text, as [red, normal]* pairs. */
		void sendChat(List<String[]> parts);
	}

	final RoomData data = new RoomData();
	final List<Box> infoBoxes = new ArrayList<>();
	Box totalBox;
	/** What each room's infobox added to the total time, taken back off if that room is restarted. */
	private final Map<String, Integer> roomTotals = new HashMap<>();
	private final Host host;
	private int region = -1;
	private int previousRegion = -1;
	private String instanceKey = "";

	private boolean considerCrabs = true;
	private int downs;
	private int wave;
	private boolean waveSpawned;
	private int demiCount;
	private final Map<Integer, Integer> nylos = new HashMap<>();
	private boolean considerTeleport = true;

	RoomTimers(Host host)
	{
		this.host = host;
	}

	int region()
	{
		return region;
	}

	void reset()
	{
		data.clear();
		data.totalTime = 0;
		infoBoxes.clear();
		totalBox = null;
		roomTotals.clear();
		region = previousRegion = -1;
		instanceKey = "";
		resetRoom();
	}

	private void resetRoom()
	{
		considerCrabs = true;
		downs = 0;
		wave = 0;
		waveSpawned = false;
		demiCount = 0;
		nylos.clear();
		considerTeleport = true;
	}

	private void clearRoom()
	{
		data.clear();
		resetRoom();
	}

	/** Restart room: this attempt's splits go, and so do the room's infobox and its share of the total. */
	void restartRoom()
	{
		String name = roomName(region == SOTETSEG_MAZE ? SOTETSEG : region);
		if (name != null)
		{
			infoBoxes.removeIf(b -> b.name.equals(name));
			Integer added = roomTotals.remove(name);
			data.totalTime -= added == null ? 0 : added;
			if (totalBox != null)
			{
				totalBox = data.totalTime > 0 ? totalBox(data.totalTime) : null;
			}
		}
		clearRoom();
	}

	private int time()
	{
		return data.getTime(host.tick());
	}

	private boolean hiddenSplit()
	{
		return !host.settings().displayTimeSplits();
	}

	/**
	 * The plugin's region bookkeeping (TheatreQOLPlugin.onGameTick): a new room clears the splits, except stepping into
	 * Sotetseg's maze or onto Maiden from outside the raid. A new instance of the same room is a new room too.
	 */
	void setRegion(int region, String instanceKey)
	{
		this.region = region;
		boolean sote = region == SOTETSEG || region == SOTETSEG_MAZE;
		if (region != previousRegion)
		{
			boolean intoMaze = region == SOTETSEG_MAZE && previousRegion == SOTETSEG;
			boolean ontoMaiden = region == MAIDEN && previousRegion == -1;
			if (intoMaze || ontoMaiden)
			{
				this.instanceKey = instanceKey;
				return;
			}
			clearRoom();
			previousRegion = region;
		}
		else if (!sote && region != -1 && !this.instanceKey.isEmpty() && !instanceKey.equals(this.instanceKey))
		{
			clearRoom();
		}
		this.instanceKey = instanceKey;
	}

	private boolean crossedLine(int x, int y0, int y1)
	{
		for (int[] p : host.playerRealTiles())
		{
			if ((p[0] & 63) == x && (p[1] & 63) >= y0 && (p[1] & 63) <= y1)
			{
				return true;
			}
		}
		return false;
	}

	/** onGameTick: the rooms' starts and the live room time. Call after the tick's spawns, as RuneLite posts them. */
	void onGameTick(int roomStatus)
	{
		RoomData d = data;
		int tick = host.tick();
		switch (region)
		{
			case MAIDEN:
				if (!d.has("Starting Tick") && crossedLine(32, 29, 32))
				{
					d.start(tick, false);
					d.add(RoomData.item("Room", d.getTime(tick), 99, false, "30s"));
				}
				if (roomStatus == 1)
				{
					d.start(tick, true);
				}
				considerCrabs = true;
				break;
			case BLOAT:
				if (!d.has("Starting Tick") && crossedLine(39, 30, 33))
				{
					d.start(tick, false);
				}
				if (roomStatus == 1)
				{
					d.start(tick, true);
				}
				break;
			case NYLOCAS:
				if (roomStatus == 1 && d.start(tick, true))
				{
					d.add(RoomData.item("Room", d.getTime(tick), 99, false, "Boss"));
				}
				for (Iterator<Map.Entry<Integer, Integer>> it = nylos.entrySet().iterator(); it.hasNext(); )
				{
					Map.Entry<Integer, Integer> e = it.next();
					if (e.getValue() <= 0)
					{
						it.remove();
					}
					else
					{
						e.setValue(e.getValue() - 1);
					}
				}
				waveSpawned = false;
				break;
			case SOTETSEG:
			case SOTETSEG_MAZE:
				if (roomStatus == 1 && d.start(tick, true))
				{
					d.add(RoomData.item("Room", d.getTime(tick), 99, false, "33%"));
				}
				considerTeleport = true;
				break;
			case XARPUS:
				if (roomStatus == 1)
				{
					d.start(tick, true);
				}
				break;
			case VERZIK:
				if (roomStatus == 1 && d.start(tick, true))
				{
					d.add(RoomData.item("Room", d.getTime(tick), 99, false, "P2"));
				}
				break;
			default:
				return;
		}
		if (d.shouldTrack && !d.data.isEmpty())
		{
			d.updateTotalTime(tick);
		}
	}

	void onNpcSpawned(int index, int id, String name, int realX, int realY)
	{
		RoomData d = data;
		switch (region)
		{
			case MAIDEN:
				if ("Nylocas Matomenos".equals(name) && !d.data.isEmpty() && considerCrabs)
				{
					considerCrabs = false;
					boolean hidden = hiddenSplit();
					if (!d.has("70s"))
					{
						d.add(RoomData.item("70s", time(), 1, hidden, ""));
					}
					else if (!d.has("50s"))
					{
						d.add(RoomData.item("50s", time(), 2, hidden, "70s"));
					}
					else if (!d.has("30s"))
					{
						d.add(RoomData.item("30s", time(), 3, hidden, "50s"));
					}
				}
				if ("The Maiden of Sugadinti".equals(name) && d.start(host.tick(), false))
				{
					d.add(RoomData.item("Room", time(), 99, false, "30s"));
				}
				break;
			case NYLOCAS:
				if (NYLO_BOSS_DROPPING.contains(id))
				{
					d.add(RoomData.item("Boss", time(), 6, hiddenSplit(), "Cleanup"));
				}
				else if (id == NYLO_DEMI_MELEE && "Nylocas Prinkipas".equals(name))
				{
					demiCount++;
					d.add(RoomData.item("Demi " + demiCount, time(), demiCount, true, demiCount > 1 ? "Demi " + (demiCount - 1) : ""));
				}
				else if (PILLARS.contains(id))
				{
					d.start(host.tick(), false);
				}
				else if (name != null && NYLO_WAVE_NAMES.contains(name))
				{
					nylos.put(index, NYLO_LIFE);
					if (!waveSpawned && NYLO_SPAWNS.contains((realX & 63) + "," + (realY & 63)))
					{
						wave++;
						waveSpawned = true;
						if (wave == NYLO_WAVES_TOTAL)
						{
							d.add(RoomData.item("Waves", time(), 4, hiddenSplit(), d.has("Demi 3") ? "Demi 3" : ""));
						}
					}
				}
				break;
			case XARPUS:
				if ("Xarpus".equals(name) && XARPUS_P1.contains(id))
				{
					d.start(host.tick(), false);
				}
				break;
			case VERZIK:
				if (VERZIK_REDS.contains(id) && !d.has("Reds"))
				{
					d.add(RoomData.item("Reds", time(), -1, false, ""));
				}
				break;
			default:
				break;
		}
	}

	void onNpcChanged(int id, String name)
	{
		RoomData d = data;
		switch (region)
		{
			case SOTETSEG:
			case SOTETSEG_MAZE:
				if ("Sotetseg".equals(name) && SOTETSEG_CLICKABLE.contains(id))
				{
					d.start(host.tick(), false);
				}
				break;
			case XARPUS:
				if (!"Xarpus".equals(name))
				{
					break;
				}
				if (XARPUS_P1.contains(id))
				{
					d.start(host.tick(), false);
				}
				else if (XARPUS_P23.contains(id) && !d.has("Exhumeds"))
				{
					d.add(RoomData.item("Exhumeds", time(), 1, false, ""));
				}
				break;
			case VERZIK:
				if (VERZIK_P1.contains(id))
				{
					d.start(host.tick(), false);
				}
				break;
			default:
				break;
		}
	}

	void onNpcDespawned(int index, int id)
	{
		RoomData d = data;
		switch (region)
		{
			case NYLOCAS:
				nylos.remove(index);
				if (nylos.isEmpty() && wave == NYLO_WAVES_TOTAL && !d.has("Cleanup"))
				{
					d.add(RoomData.item("Cleanup", time(), 5, false, "Waves"));
				}
				break;
			case VERZIK:
				if (VERZIK_P1.contains(id) && !d.has("P1"))
				{
					d.add(RoomData.item("P1", time(), -1, hiddenSplit(), ""));
				}
				break;
			default:
				break;
		}
	}

	/** AnimationChanged: [npcName] is null for a player. */
	void onAnimation(int seq, String npcName)
	{
		RoomData d = data;
		switch (region)
		{
			case BLOAT:
				if ("Pestilent Bloat".equals(npcName) && seq == BLOAT_SLEEP && d.has("Starting Tick"))
				{
					downs++;
					d.add(RoomData.item("Down " + downs, time(), downs, true, ""));
				}
				break;
			case SOTETSEG:
			case SOTETSEG_MAZE:
				if (considerTeleport && seq == TELEPORT_OTHER_IMPACT)
				{
					boolean second = d.has("66%");
					d.add(RoomData.item(second ? "33%" : "66%", time(), second ? 2 : 1, hiddenSplit(), ""));
					considerTeleport = false;
				}
				break;
			case VERZIK:
				if (seq == VERZIK_P2_DEATH && !d.has("P2"))
				{
					d.add(RoomData.item("P2", time(), -1, hiddenSplit(), ""));
				}
				break;
			default:
				break;
		}
	}

	/** OverheadTextChanged on Xarpus: his screech. */
	void onOverheadText(String npcName)
	{
		if (region == XARPUS && "Xarpus".equals(npcName) && !data.has("Screech") && data.has("Starting Tick"))
		{
			data.add(RoomData.item("Screech", time(), 2, false, ""));
		}
	}

	void onSplitsShownChanged(boolean shown)
	{
		data.updateHiddenItems(!shown);
	}

	/** The room-complete game messages, tags stripped (the rooms' *_WAVE patterns). */
	private static Pattern wavePattern(int region)
	{
		switch (region)
		{
			case MAIDEN: return Pattern.compile("Wave 'The Maiden of Sugadinti' \\(.*\\) complete!");
			case BLOAT: return Pattern.compile("Wave 'The Pestilent Bloat' \\(.*\\) complete!");
			case NYLOCAS: return Pattern.compile("Wave 'The Nylocas' \\(.*\\) complete!");
			case SOTETSEG: return Pattern.compile("Wave 'Sotetseg' \\(.*\\) complete!");
			case XARPUS: return Pattern.compile("Wave 'Xarpus' \\(.*\\) complete!");
			case VERZIK: return Pattern.compile("Wave 'The Final Challenge' \\(.*\\) complete!");
			default: return null;
		}
	}

	/** The rooms' names and their infobox images (the rooms' BOSS_IMAGE item ids). */
	static String roomName(int region)
	{
		switch (region)
		{
			case MAIDEN: return "Maiden";
			case BLOAT: return "Bloat";
			case NYLOCAS: return "Nylocas";
			case SOTETSEG: return "Sotetseg";
			case XARPUS: return "Xarpus";
			case VERZIK: return "Verzik";
			default: return null;
		}
	}

	private static int roomImage(int region)
	{
		switch (region)
		{
			case MAIDEN: return 25748;
			case BLOAT: return 25749;
			case NYLOCAS: return 25750;
			case SOTETSEG: return 25751;
			case XARPUS: return 25752;
			default: return 22473;
		}
	}

	void onChatMessage(String stripped)
	{
		int room = region == SOTETSEG_MAZE ? SOTETSEG : region;
		Pattern pattern = wavePattern(room);
		if (pattern == null || !pattern.matcher(stripped).find() || !data.has("Starting Tick"))
		{
			return;
		}
		data.shouldTrack = false;
		RoomData.Item roomItem = data.find("Room");
		if (roomItem != null)
		{
			roomItem.value = time();
		}
		else
		{
			data.updateTotalTime(host.tick());
		}
		TimeDisplayType display = host.settings().displayRoomTimes();
		if (display.isInfobox())
		{
			buildInfobox(room);
		}
		if (display.isChat())
		{
			sendChatTimes(room);
		}
	}

	/** Each room's split names in order, for its tooltip and chat line (before "Complete"). */
	private static String[] splitNames(int region)
	{
		switch (region)
		{
			case MAIDEN: return new String[]{"70s", "50s", "30s"};
			case NYLOCAS: return new String[]{"Waves", "Cleanup", "Boss"};
			case SOTETSEG: return new String[]{"66%", "33%"};
			case XARPUS: return new String[]{"Exhumeds", "Screech"};
			case VERZIK: return new String[]{"P1", "Reds", "P2"};
			default: return new String[0];
		}
	}

	/** Maiden's splits read 70% / 50% / 30% in its tooltip and chat line. */
	private static String splitLabel(int region, String name)
	{
		return region == MAIDEN ? name.replaceFirst("s", "%") : name;
	}

	private void buildInfobox(int region)
	{
		String name = roomName(region);
		if (name == null || data.data.isEmpty())
		{
			return;
		}
		RoomData d = data;
		int room = d.findValue("Room");
		String tooltip;
		if (d.isException())
		{
			tooltip = "Complete - " + RoomData.formatTime(room) + "*";
		}
		else if (region == BLOAT)
		{
			StringBuilder parts = new StringBuilder();
			if (host.settings().trackDowns())
			{
				if (downs == 0)
				{
					parts.append("No downs");
				}
				for (int i = 1; i <= downs; i++)
				{
					int v = d.findValue("Down " + i);
					parts.append("Down ").append(i).append(" - ").append(RoomData.formatTime(v))
						.append(i > 1 ? RoomData.formatDiff(v, d.findValue("Down " + (i - 1))) : "").append("</br>");
				}
			}
			tooltip = parts + "Complete - " + RoomData.formatTime(room);
		}
		else
		{
			String[] names = splitNames(region);
			List<String> lines = new ArrayList<>();
			for (int i = 0; i < names.length; i++)
			{
				int v = d.findValue(names[i]);
				lines.add(splitLabel(region, names[i]) + " - " + RoomData.formatTime(v)
					+ (i > 0 ? RoomData.formatDiff(v, d.findValue(names[i - 1])) : ""));
			}
			String last = names.length > 0 ? names[names.length - 1] : null;
			lines.add("Complete - " + RoomData.formatTime(room) + (last != null ? RoomData.formatDiff(room, d.findValue(last)) : ""));
			tooltip = String.join("</br>", lines);
		}
		infoBoxes.removeIf(b -> b.name.equals(name));
		infoBoxes.add(new Box(name, roomImage(region), RoomData.infoboxText(RoomData.formatTime(room)), tooltip));
		int before = data.totalTime;
		updateTotalTimeInfoBox();
		roomTotals.merge(name, data.totalTime - before, Integer::sum);
	}

	private static Box totalBox(int total)
	{
		return new Box("Total Time", TOTAL_TIME_IMAGE, RoomData.infoboxText(RoomData.formatTime(total)), "Challenge Time");
	}

	private void updateTotalTimeInfoBox()
	{
		if (!host.settings().displayTotalTime())
		{
			totalBox = null;
			return;
		}
		data.addRoomTimeToTotal();
		totalBox = data.totalTime > 0 ? totalBox(data.totalTime) : null;
	}

	private static String[] part(String red, String normal)
	{
		return new String[]{red, normal};
	}

	private void sendChatTimes(int region)
	{
		RoomData d = data;
		boolean validation = host.settings().roomTimeValidation();
		String roomName = roomName(region);
		int room = d.findValue("Room");
		if (d.isException())
		{
			if (validation)
			{
				host.sendChat(Collections.singletonList(part(roomName + " - Room Complete", " - " + RoomData.formatTime(room) + "*")));
			}
			return;
		}
		String last = "";
		if (region == BLOAT)
		{
			if (downs > 0 && host.settings().trackDowns())
			{
				List<String[]> parts = new ArrayList<>();
				for (int i = 1; i <= downs; i++)
				{
					int v = d.findValue("Down " + i);
					String diff = i > 1 ? RoomData.formatDiff(v, d.findValue("Down " + (i - 1))) : "";
					if (i > 1)
					{
						parts.add(part("", " - "));
					}
					parts.add(part("Down " + i, " - " + RoomData.formatTime(v) + diff));
				}
				host.sendChat(parts);
			}
			last = downs > 0 ? "Down " + downs : "";
		}
		else
		{
			String[] names = splitNames(region);
			List<String[]> parts = new ArrayList<>();
			for (int i = 0; i < names.length; i++)
			{
				int v = d.findValue(names[i]);
				String diff = i > 0 ? RoomData.formatDiff(v, d.findValue(names[i - 1])) : "";
				// Verzik's line puts " - " before its differences (VerzikHandler.sendChatTimes).
				String tail = region == VERZIK && !diff.isEmpty() ? " - " + diff.trim() : diff;
				if (i > 0)
				{
					parts.add(part("", " - "));
				}
				parts.add(part(splitLabel(region, names[i]), " - " + RoomData.formatTime(v) + tail));
			}
			if (!parts.isEmpty())
			{
				host.sendChat(parts);
			}
			last = names.length > 0 ? names[names.length - 1] : "";
		}
		if (validation)
		{
			host.sendChat(Collections.singletonList(part(roomName + " - Room Complete",
				" - " + RoomData.formatTime(room) + (!last.isEmpty() ? RoomData.formatDiff(room, d.findValue(last)) : ""))));
		}
	}
}
