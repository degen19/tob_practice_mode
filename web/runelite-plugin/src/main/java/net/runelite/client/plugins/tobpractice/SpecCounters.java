package net.runelite.client.plugins.tobpractice;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * SpecialCounterPlugin's counters, for the whole raid: per weapon, everyone's hits (or damage) on the boss being
 * specced, with each raider's share. A spec on an NPC it hasn't counted yet, or that NPC dying, starts them over.
 */
final class SpecCounters
{
	static final class Counter
	{
		final int weapon;
		int count;
		final Map<String, Integer> party = new LinkedHashMap<>();

		Counter(int weapon)
		{
			this.weapon = weapon;
		}
	}

	private final Map<Integer, Counter> counters = new LinkedHashMap<>();
	private final Set<Integer> targets = new HashSet<>();

	void add(int weapon, int damage, int target, String who)
	{
		if (!SpecialWeapons.valid(weapon))
		{
			return;
		}
		if (!targets.contains(target))
		{
			if (!targets.isEmpty())
			{
				clear();
			}
			targets.add(target);
		}
		int hit = SpecialWeapons.DAMAGE[weapon] ? damage : 1;
		Counter c = counters.computeIfAbsent(weapon, Counter::new);
		c.count += hit;
		c.party.merge(who, hit, Integer::sum);
	}

	/** True if that NPC was the one being counted (the counters are gone). */
	boolean npcDied(int index)
	{
		if (!targets.contains(index))
		{
			return false;
		}
		clear();
		return true;
	}

	Map<Integer, Counter> counters()
	{
		return counters;
	}

	void clear()
	{
		counters.clear();
		targets.clear();
	}

	/** SpecialCounter.getTooltip: the total, then each raider's share. */
	static String tooltip(Counter c)
	{
		StringBuilder out = new StringBuilder(SpecialWeapons.tooltipLine(c.weapon, c.count));
		for (Map.Entry<String, Integer> e : c.party.entrySet())
		{
			out.append("</br>").append(e.getKey()).append(": ").append(SpecialWeapons.tooltipLine(c.weapon, e.getValue()));
		}
		return out.toString();
	}
}
