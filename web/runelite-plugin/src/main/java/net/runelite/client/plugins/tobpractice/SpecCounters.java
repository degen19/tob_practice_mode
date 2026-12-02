package net.runelite.client.plugins.tobpractice;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * SpecialCounterPlugin's counters, for the whole raid: per weapon, everyone's hits (or damage) on the boss being
 * specced, with each raider's share, and the defence drain (PercentageInfobox). A spec on an NPC it hasn't counted
 * yet, or that NPC dying, starts them over.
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
	/** What's left of the target's defence (1 = untouched), as PercentageInfobox keeps it. */
	private float drain = 1f;
	private int drainWeapon = -1;

	/**
	 * A spec: a hit adds 1 (or its damage) to its weapon's counter under [who] and drains defence for the Dragon
	 * warhammer and Elder maul; a miss (0) counts nothing. Returns the counter added to, or null for a miss.
	 */
	Counter add(int weapon, int damage, int target, String who)
	{
		if (!SpecialWeapons.valid(weapon))
		{
			return null;
		}
		if (!targets.contains(target))
		{
			if (!targets.isEmpty())
			{
				clear();
			}
			targets.add(target);
		}
		if (damage <= 0)
		{
			return null;
		}
		if (SpecialWeapons.DRAIN[weapon] > 0)
		{
			drain *= SpecialWeapons.DRAIN[weapon];
			if (drainWeapon == -1)
			{
				drainWeapon = weapon;
			}
		}
		int hit = SpecialWeapons.DAMAGE[weapon] ? damage : 1;
		Counter c = counters.computeIfAbsent(weapon, Counter::new);
		c.count += hit;
		c.party.merge(who, hit, Integer::sum);
		return c;
	}

	/** The weapon whose image the drain infobox shows (the first to drain), or -1 while nothing has. */
	int drainWeapon()
	{
		return drainWeapon;
	}

	/** PercentageInfobox.getText: the defence taken off, as a whole percent. */
	String drainText()
	{
		return (int) ((1.0f - drain) * 100.0f) + "%";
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
		drain = 1f;
		drainWeapon = -1;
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
