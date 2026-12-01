package net.runelite.client.plugins.tobpractice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

public class ServerDataTest
{
	@Test
	public void vengeanceVarps()
	{
		assertTrue(ServerData.isPartyVeng(7950));
		assertTrue(ServerData.isPartyVeng(7954));
		assertFalse(ServerData.isPartyVeng(7955));
		assertFalse(ServerData.isPartyVeng(7947));
		assertEquals(-1, ServerData.vengIndex(0));
		assertEquals(0, ServerData.vengIndex(1));
		assertEquals(2047, ServerData.vengIndex(2048));
	}
}
