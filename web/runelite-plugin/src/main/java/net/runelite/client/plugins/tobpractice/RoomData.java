package net.runelite.client.plugins.tobpractice;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** ToB QoL's RoomDataHandler and RoomDataItem: one room's splits, counted from its "Starting Tick". */
class RoomData
{
	private static final int TICK_LENGTH = 600;

	static final class Item
	{
		final String name;
		int value;
		/** -1 when unsorted; "Room" is 99. */
		final int sort;
		boolean hidden;
		/** The split this one's difference is taken from ("" for none). */
		final String compareName;
		/** A start taken from the room status rather than the room's own trigger: only the room's time is trusted. */
		final boolean exception;

		Item(String name, int value, int sort, boolean hidden, String compareName, boolean exception)
		{
			this.name = name;
			this.value = value;
			this.sort = sort;
			this.hidden = hidden;
			this.compareName = compareName;
			this.exception = exception;
		}
	}

	static final class Line
	{
		final String left;
		final String right;

		Line(String left, String right)
		{
			this.left = left;
			this.right = right;
		}
	}

	final List<Item> data = new ArrayList<>();
	boolean shouldTrack;
	int totalTime;

	static Item item(String name, int value, int sort, boolean hidden, String compareName)
	{
		return new Item(name, value, sort, hidden, compareName, false);
	}

	/** RoomInfoUtil.formatTime: m:ss.t (the first digit of the milliseconds). */
	static String formatTime(int ticks)
	{
		long millis = (long) ticks * TICK_LENGTH;
		String tenths = String.valueOf(Math.floorMod(millis, 1000L)).substring(0, 1);
		long minutes = (millis / 60000) % 60;
		long seconds = (millis / 1000) % 60;
		return String.format("%d:%02d.%s", minutes, seconds, tenths);
	}

	/** RoomInfoUtil.formatTime(current, previous): " (difference)". */
	static String formatDiff(int current, int previous)
	{
		return " (" + formatTime(current - previous) + ")";
	}

	/** The text of an infobox: the time up to its tenths. */
	static String infoboxText(String time)
	{
		int dot = time.indexOf('.');
		return dot < 0 ? time : time.substring(0, dot);
	}

	Item find(String name)
	{
		for (Item d : data)
		{
			if (d.name.equals(name))
			{
				return d;
			}
		}
		return null;
	}

	boolean has(String name)
	{
		return find(name) != null;
	}

	int findValue(String name)
	{
		Item d = find(name);
		return d == null ? 0 : d.value;
	}

	void add(Item entry)
	{
		data.add(entry);
	}

	/** Starts tracking from [tick], unless a start is already in. */
	boolean start(int tick, boolean exception)
	{
		if (has("Starting Tick"))
		{
			return false;
		}
		add(new Item("Starting Tick", tick, -1, true, "", exception));
		shouldTrack = true;
		return true;
	}

	int getTime(int tick)
	{
		return tick - findValue("Starting Tick");
	}

	void updateTotalTime(int tick)
	{
		Item room = find("Room");
		if (room != null)
		{
			room.value = getTime(tick);
		}
		else
		{
			add(item("Room", getTime(tick), 99, false, ""));
		}
	}

	void updateHiddenItems(boolean hidden)
	{
		for (Item d : data)
		{
			if (!d.name.equals("Starting Tick") && !d.name.equals("Room"))
			{
				d.hidden = hidden;
			}
		}
	}

	void addRoomTimeToTotal()
	{
		Item room = find("Room");
		if (room != null)
		{
			totalTime += room.value;
		}
	}

	boolean isException()
	{
		Item start = find("Starting Tick");
		return start != null && start.exception;
	}

	void clear()
	{
		data.clear();
		shouldTrack = false;
	}

	/** RoomDataHandler.preRenderRoomTimes: the live overlay's lines. */
	List<Line> lines(boolean splitDifferences)
	{
		List<Line> out = new ArrayList<>();
		if (data.isEmpty())
		{
			out.add(new Line("Room", formatTime(0)));
			return out;
		}
		if (isException())
		{
			out.add(new Line("Room", formatTime(findValue("Room")) + "*"));
			return out;
		}
		List<Item> sorted = new ArrayList<>(data);
		sorted.sort(Comparator.comparingInt(d -> d.sort));
		for (Item d : sorted)
		{
			if (d.hidden)
			{
				continue;
			}
			boolean comparable = !d.compareName.isEmpty() && !(shouldTrack && d.name.equals("Room")) && has(d.compareName);
			out.add(new Line(d.name, formatTime(d.value) + (splitDifferences && comparable ? formatDiff(d.value, findValue(d.compareName)) : "")));
		}
		return out;
	}
}
