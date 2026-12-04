package net.runelite.client.plugins.tobpractice;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Nylo Death Indicators' bookkeeping: which nylocas (by NPC index) the server has marked dead, from the
 * tob_nylo_doom_* varps. Only a change counts: what a varp holds when it's first read is a baseline.
 */
final class NyloDooms
{
	static final int UNCHANGED = -1;

	private final Map<Integer, Integer> lastValues = new HashMap<>();
	private final Set<Integer> doomed = new HashSet<>();

	void baseline(int varp, int value)
	{
		lastValues.put(varp, value);
	}

	/** Applies a doom varp's new value; returns the NPC index it changed, or {@link #UNCHANGED}. */
	int apply(int varp, int value)
	{
		Integer last = lastValues.put(varp, value);
		if (last == null || last == value || ServerData.doomSerial(value) == 0)
		{
			return UNCHANGED;
		}
		int index = ServerData.doomIndex(value);
		if (ServerData.doomRevealed(value))
		{
			doomed.remove(index);
		}
		else
		{
			doomed.add(index);
		}
		return index;
	}

	boolean isDoomed(int index)
	{
		return doomed.contains(index);
	}

	boolean isEmpty()
	{
		return doomed.isEmpty();
	}

	Set<Integer> doomed()
	{
		return doomed;
	}

	void forget(int index)
	{
		doomed.remove(index);
	}

	void clear()
	{
		doomed.clear();
		lastValues.clear();
	}
}
