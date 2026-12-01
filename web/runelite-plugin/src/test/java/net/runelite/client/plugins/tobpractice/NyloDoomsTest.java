package net.runelite.client.plugins.tobpractice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class NyloDoomsTest
{
	private static int value(int index, int serial, boolean revealed)
	{
		return index | serial << 16 | (revealed ? 1 << 30 : 0);
	}

	@Test
	void baselineIsNotApplied()
	{
		NyloDooms d = new NyloDooms();
		assertEquals(NyloDooms.UNCHANGED, d.apply(7900, value(12, 5, false)));
		assertFalse(d.isDoomed(12));
	}

	@Test
	void dooms_thenReveals()
	{
		NyloDooms d = new NyloDooms();
		d.baseline(7900, 0);
		d.baseline(7901, 0);
		assertEquals(12, d.apply(7900, value(12, 1, false)));
		assertTrue(d.isDoomed(12));
		assertEquals(12, d.apply(7901, value(12, 2, true)));
		assertFalse(d.isDoomed(12));
	}

	@Test
	void sameValueAgainIsNoChange()
	{
		NyloDooms d = new NyloDooms();
		d.baseline(7900, 0);
		d.apply(7900, value(40, 3, false));
		assertEquals(NyloDooms.UNCHANGED, d.apply(7900, value(40, 3, false)));
	}

	@Test
	void ringWrapsOntoAnotherNylocas()
	{
		NyloDooms d = new NyloDooms();
		for (int i = 0; i < 16; i++)
		{
			d.baseline(7900 + i, 0);
		}
		for (int i = 0; i < 20; i++)
		{
			d.apply(7900 + i % 16, value(100 + i, i + 1, false));
		}
		for (int i = 0; i < 20; i++)
		{
			assertTrue(d.isDoomed(100 + i));
		}
		d.forget(105);
		assertFalse(d.isDoomed(105));
	}

	@Test
	void serialZeroIsIgnored()
	{
		NyloDooms d = new NyloDooms();
		d.baseline(7900, value(7, 1, false));
		assertEquals(NyloDooms.UNCHANGED, d.apply(7900, 0));
		assertFalse(d.isDoomed(0));
	}

	@Test
	void isNyloDoomRange()
	{
		assertTrue(ServerData.isNyloDoom(7900));
		assertTrue(ServerData.isNyloDoom(7915));
		assertFalse(ServerData.isNyloDoom(7916));
		assertFalse(ServerData.isNyloDoom(7899));
	}
}
