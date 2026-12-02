package net.runelite.client.plugins.tobpractice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SpecCountersTest
{
	private static final int DWH = 0;
	private static final int BGS = 3;

	@Test
	void countsHitsAndAddsDamage()
	{
		SpecCounters c = new SpecCounters();
		c.add(DWH, 50, 7, "You");
		c.add(DWH, 41, 7, "x1_w2");
		c.add(BGS, 60, 7, "x2_w2");
		c.add(BGS, 45, 7, "x2_w2");
		assertEquals(2, c.counters().get(DWH).count);
		assertEquals(105, c.counters().get(BGS).count);
		assertEquals("Dragon Warhammer special has hit 2 times.</br>You: Dragon Warhammer special has hit 1 time.</br>x1_w2: Dragon Warhammer special has hit 1 time.",
			SpecCounters.tooltip(c.counters().get(DWH)));
		assertEquals("Bandos Godsword special has hit 105 total.</br>x2_w2: Bandos Godsword special has hit 105 total.", SpecCounters.tooltip(c.counters().get(BGS)));
	}

	@Test
	void newTargetOrDeathStartsOver()
	{
		SpecCounters c = new SpecCounters();
		c.add(DWH, 50, 7, "You");
		c.add(DWH, 30, 9, "You");
		assertEquals(1, c.counters().size());
		assertEquals(1, c.counters().get(DWH).count);
		assertFalse(c.npcDied(7));
		assertTrue(c.npcDied(9));
		assertTrue(c.counters().isEmpty());
	}

	@Test
	void decodesSpecVarps()
	{
		int v = 5 | 77 << 11 | 3 << 22 | 9 << 26;
		assertEquals(5, ServerData.specIndex(v));
		assertEquals(77, ServerData.specDamage(v));
		assertEquals(3, ServerData.specWeapon(v));
		assertEquals(9, ServerData.specSerial(v));
		assertEquals(1234, ServerData.specTarget(1234 | 9 << 16, 9));
		assertEquals(-1, ServerData.specTarget(1234 | 8 << 16, 9));
		assertTrue(ServerData.isPartySpec(7937));
		assertFalse(ServerData.isPartySpec(7940));
	}

	@Test
	void defenceDrainAndMisses()
	{
		final int em = 10;
		SpecCounters c = new SpecCounters();
		assertEquals(null, c.add(DWH, 0, 3, "You"), "a miss counts nothing");
		assertTrue(c.counters().isEmpty());
		assertEquals(-1, c.drainWeapon());
		c.add(DWH, 40, 3, "You");
		assertEquals("30%", c.drainText());
		c.add(DWH, 22, 3, "x1_w2");
		assertEquals("51%", c.drainText());
		c.add(em, 60, 3, "You");
		assertEquals("68%", c.drainText());
		assertEquals(DWH, c.drainWeapon());
		c.add(BGS, 50, 3, "You");
		assertEquals("68%", c.drainText());
		c.add(em, 0, 4, "You");
		assertEquals(-1, c.drainWeapon(), "a spec on a new NPC, even a miss, starts over");
		assertEquals("0%", c.drainText());
		SpecCounters e = new SpecCounters();
		for (String want : new String[]{"35%", "57%", "72%"})
		{
			e.add(em, 10, 1, "You");
			assertEquals(want, e.drainText());
		}
		assertEquals("Dragon Warhammer special attack threshold reached!", SpecialWeapons.thresholdMessage(DWH));
	}
}
