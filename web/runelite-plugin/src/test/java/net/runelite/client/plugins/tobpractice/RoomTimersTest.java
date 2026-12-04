package net.runelite.client.plugins.tobpractice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The browser port's RoomTimers test, against the Java port. */
public class RoomTimersTest
{
	private int tick;
	private List<int[]> players = new ArrayList<>();
	private final List<String> chat = new ArrayList<>();
	private final RoomTimers.Settings settings = new RoomTimers.Settings()
	{
		@Override
		public TimeDisplayType displayRoomTimes()
		{
			return TimeDisplayType.ALL;
		}

		@Override
		public boolean displayTimeSplits()
		{
			return true;
		}

		@Override
		public boolean roomTimeValidation()
		{
			return true;
		}

		@Override
		public boolean displayTotalTime()
		{
			return true;
		}

		@Override
		public boolean trackDowns()
		{
			return true;
		}
	};
	private final RoomTimers timers = new RoomTimers(new RoomTimers.Host()
	{
		@Override
		public int tick()
		{
			return tick;
		}

		@Override
		public RoomTimers.Settings settings()
		{
			return settings;
		}

		@Override
		public Iterable<int[]> playerRealTiles()
		{
			return players;
		}

		@Override
		public void sendChat(List<String[]> parts)
		{
			StringBuilder line = new StringBuilder();
			for (String[] p : parts)
			{
				line.append(p[0]).append(p[1]);
			}
			chat.add(line.toString());
		}
	});

	private static final int MAIDEN_X = (12613 >> 8) << 6;
	private static final int MAIDEN_Y = (12613 & 0xff) << 6;

	private void clearMaiden()
	{
		timers.setRegion(RoomTimers.MAIDEN, "a");
		tick = 100;
		players = List.of(new int[]{MAIDEN_X + 31, MAIDEN_Y + 30});
		timers.onGameTick(0);
		assertFalse(timers.data.has("Starting Tick"));
		tick = 101;
		players = List.of(new int[]{MAIDEN_X + 32, MAIDEN_Y + 30});
		timers.onGameTick(1);
		assertEquals(101, timers.data.findValue("Starting Tick"));
		for (int t : new int[]{131, 161, 191})
		{
			tick = t;
			timers.onNpcSpawned(1, 0, "Nylocas Matomenos", 0, 0);
			timers.onNpcSpawned(2, 0, "Nylocas Matomenos", 0, 0);
			timers.onGameTick(1);
		}
		tick = 251;
		timers.onChatMessage("Wave 'The Maiden of Sugadinti' (Normal Mode) complete!Duration: 1:30.00Total: 1:30.00");
	}

	@Test
	public void maiden()
	{
		clearMaiden();
		assertEquals(30, timers.data.findValue("70s"));
		assertEquals(60, timers.data.findValue("50s"));
		assertEquals(90, timers.data.findValue("30s"));
		assertEquals(150, timers.data.findValue("Room"));
		assertEquals("70% - 0:18.0 - 50% - 0:36.0 (0:18.0) - 30% - 0:54.0 (0:18.0)", chat.get(0));
		assertEquals("Maiden - Room Complete - 1:30.0 (0:36.0)", chat.get(1));
		assertEquals("1:30", timers.infoBoxes.get(0).text);
		assertEquals("70% - 0:18.0</br>50% - 0:36.0 (0:18.0)</br>30% - 0:54.0 (0:18.0)</br>Complete - 1:30.0 (0:36.0)", timers.infoBoxes.get(0).tooltip);
		assertEquals("1:30", timers.totalBox.text);
		tick = 260;
		timers.onGameTick(1);
		assertEquals(150, timers.data.findValue("Room"), "stopped at the wave message");
	}

	@Test
	public void restartDropsTheAttempt()
	{
		clearMaiden();
		timers.restartRoom();
		assertTrue(timers.data.data.isEmpty());
		assertTrue(timers.infoBoxes.isEmpty());
		assertNull(timers.totalBox);
		assertEquals(0, timers.data.totalTime);
		tick = 300;
		timers.onGameTick(1);
		assertEquals(300, timers.data.findValue("Starting Tick"), "the next attempt starts its own clock");
		tick = 400;
		timers.onChatMessage("Wave 'The Maiden of Sugadinti' (Normal Mode) complete!Duration: 1:00.00Total: 1:00.00");
		assertEquals(1, timers.infoBoxes.size());
		assertEquals("1:00", timers.totalBox.text, "only the new attempt counts");
	}

	@Test
	public void nylocasAndSotetseg()
	{
		timers.setRegion(RoomTimers.NYLOCAS, "b");
		tick = 1000;
		timers.onNpcSpawned(50, 8358, null, 0, 0);
		timers.onGameTick(0);
		for (int w = 0; w < 31; w++)
		{
			tick = 1004 + w * 4;
			timers.onNpcSpawned(100 + w * 2, 0, "Nylocas Hagios", 17, 24);
			timers.onNpcSpawned(101 + w * 2, 0, "Nylocas Ischyros", 46, 25);
			timers.onGameTick(1);
		}
		assertEquals(124, timers.data.findValue("Waves"));
		tick = 1200;
		for (int i = 100; i < 162; i++)
		{
			timers.onNpcDespawned(i, 0);
		}
		assertEquals(200, timers.data.findValue("Cleanup"));
		tick = 1216;
		timers.onNpcSpawned(70, 8354, "Nylocas Vasilias", 0, 0);
		assertEquals(216, timers.data.findValue("Boss"));

		timers.setRegion(RoomTimers.NYLOCAS, "c");
		assertTrue(timers.data.data.isEmpty(), "a new instance of the room starts over");
		timers.setRegion(RoomTimers.SOTETSEG, "d");
		tick = 2000;
		timers.onGameTick(1);
		assertTrue(timers.data.isException());
		timers.setRegion(RoomTimers.SOTETSEG_MAZE, "e");
		timers.setRegion(RoomTimers.SOTETSEG, "f");
		assertEquals(2000, timers.data.findValue("Starting Tick"), "Sotetseg's maze keeps the splits");
	}

	@Test
	public void formatsLikeToBQoL()
	{
		assertEquals("1:30.0", RoomData.formatTime(150));
		assertEquals("0:00.6", RoomData.formatTime(1));
		assertEquals(" (0:18.0)", RoomData.formatDiff(60, 30));
		assertEquals("1:30", RoomData.infoboxText("1:30.0"));
	}
}
