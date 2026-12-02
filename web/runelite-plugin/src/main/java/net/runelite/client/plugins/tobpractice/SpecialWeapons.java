package net.runelite.client.plugins.tobpractice;

/**
 * RuneLite's SpecialWeapon (client 1.13.7), in its order: the server sends a weapon's index here
 * (enum.tob_special_counter_weapons). Damage weapons add up their damage, the others count hits.
 */
final class SpecialWeapons
{
	static final String[] NAMES = {
		"Dragon Warhammer", "Arclight", "Darklight", "Bandos Godsword", "Barrelchest Anchor", "Bone Dagger",
		"Dorgeshuun Crossbow", "Dinh's Bulwark", "Accursed Sceptre", "Tonalztics of Ralos", "Elder Maul", "Seercull",
		"Emberlight", "Eye of Ayak",
	};
	/** Each weapon's first item id, for its image. */
	static final int[] ITEMS = {13576, 19675, 6746, 11804, 10887, 8872, 8880, 21015, 27665, 28922, 21003, 6724, 29589, 31113};
	static final boolean[] DAMAGE = {false, false, false, true, true, true, true, false, false, true, false, true, false, true};
	/** computeDrainPercent on a hit: what's left of the target's defence (0 for weapons that don't drain it here). */
	static final float[] DRAIN = {0.7f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0.65f, 0, 0, 0};

	private SpecialWeapons()
	{
	}

	static boolean valid(int weapon)
	{
		return weapon >= 0 && weapon < NAMES.length;
	}

	/** sendNotification's message. */
	static String thresholdMessage(int weapon)
	{
		return NAMES[weapon] + " special attack threshold reached!";
	}

	/** SpecialCounter.buildTooltip. */
	static String tooltipLine(int weapon, int value)
	{
		if (DAMAGE[weapon])
		{
			return NAMES[weapon] + " special has hit " + value + " total.";
		}
		return NAMES[weapon] + " special has hit " + value + (value == 1 ? " time." : " times.");
	}
}
