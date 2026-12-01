package net.runelite.client.plugins.tobpractice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PredictedHitsTest
{
	private static int value(int index, int damage, int serial)
	{
		return index | damage << 11 | serial << 22;
	}

	@Test
	void baselineIsNotShown()
	{
		PredictedHits h = new PredictedHits();
		assertEquals(-1, h.apply(7920, value(5, 78, 1), 0));
		assertTrue(h.showing(0, 1800).isEmpty());
	}

	@Test
	void showsThenExpires()
	{
		PredictedHits h = new PredictedHits();
		h.baseline(7920, 0);
		assertEquals(5, h.apply(7920, value(5, 78, 1), 1000));
		assertEquals(78, h.showing(1500, 1800).get(5).damage);
		assertTrue(h.showing(2800, 1800).isEmpty());
	}

	@Test
	void newerHitReplacesOlder()
	{
		PredictedHits h = new PredictedHits();
		h.baseline(7920, 0);
		h.baseline(7921, 0);
		h.apply(7920, value(9, 40, 1), 0);
		h.apply(7921, value(9, 2047, 2), 2400);
		assertEquals(2047, h.showing(2500, 1800).get(9).damage);
	}

	@Test
	void fades()
	{
		assertEquals(1f, PredictedHits.alpha(0, 1000));
		assertEquals(1f, PredictedHits.alpha(600, 1000));
		assertEquals(0.5f, PredictedHits.alpha(800, 1000), 1e-6);
		assertEquals(0f, PredictedHits.alpha(1000, 1000));
	}

	@Test
	void decodes()
	{
		int v = value(2047, 1234, 255);
		assertEquals(2047, ServerData.hitIndex(v));
		assertEquals(1234, ServerData.hitDamage(v));
		assertEquals(255, ServerData.hitSerial(v));
		assertTrue(ServerData.isPartyHit(7927));
	}
}
