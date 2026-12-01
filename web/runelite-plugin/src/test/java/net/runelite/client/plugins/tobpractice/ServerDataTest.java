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

	@Test
	public void pingPairs()
	{
		int tile = 10304 | (4416 << 14) | (1 << 28);
		int from = 37 | (5 << 11);
		assertTrue(ServerData.isPartyPingFrom(7970));
		assertTrue(ServerData.isPartyPingFrom(7977));
		assertFalse(ServerData.isPartyPingFrom(7967));
		assertEquals(5, ServerData.pingSerial(from));
		assertEquals(0, ServerData.pingSerial(37));
		assertEquals(37, ServerData.pingIndex(from));
		assertEquals(10304, ServerData.pingX(tile));
		assertEquals(4416, ServerData.pingY(tile));
		assertEquals(1, ServerData.pingPlane(tile));
		assertEquals(52, ServerData.pingSlot(52));
		assertEquals(0, ServerData.pingSlot(256));
		assertEquals((1135 << 16) | 1, ServerData.TOB_PING_COMPONENT);
	}
}
