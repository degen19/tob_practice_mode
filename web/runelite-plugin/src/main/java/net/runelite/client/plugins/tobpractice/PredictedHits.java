package net.runelite.client.plugins.tobpractice;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Predicted Hits' bookkeeping, from the tob_party_hit_* varps: the latest hit each player (by index) threw and when it
 * came. Only a change counts: what a varp holds when it's first read is a baseline.
 */
final class PredictedHits
{
	static final class Shown
	{
		final int damage;
		final long at;

		Shown(int damage, long at)
		{
			this.damage = damage;
			this.at = at;
		}
	}

	private final Map<Integer, Integer> lastValues = new HashMap<>();
	private final Map<Integer, Shown> shown = new LinkedHashMap<>();

	void baseline(int varp, int value)
	{
		lastValues.put(varp, value);
	}

	/** Takes a hit varp's new value at time [now]; returns the player index it showed a hit for, or -1. */
	int apply(int varp, int value, long now)
	{
		Integer last = lastValues.put(varp, value);
		if (last == null || last == value || ServerData.hitSerial(value) == 0)
		{
			return -1;
		}
		int index = ServerData.hitIndex(value);
		shown.put(index, new Shown(ServerData.hitDamage(value), now));
		return index;
	}

	/** The hits still showing at [now], dropping those older than [duration] ms. */
	Map<Integer, Shown> showing(long now, int duration)
	{
		shown.values().removeIf(s -> now - s.at >= duration);
		return shown;
	}

	void forget(int index)
	{
		shown.remove(index);
	}

	void clear()
	{
		shown.clear();
		lastValues.clear();
	}

	/** Full until the last 40% of [duration], then down to 0. */
	static float alpha(long age, int duration)
	{
		float fadeFrom = duration * 0.6f;
		if (age <= fadeFrom)
		{
			return 1f;
		}
		return Math.max(0f, 1f - (age - fadeFrom) / (duration - fadeFrom));
	}
}
