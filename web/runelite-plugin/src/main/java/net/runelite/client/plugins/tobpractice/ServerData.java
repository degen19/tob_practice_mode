package net.runelite.client.plugins.tobpractice;

/** The varps the server sends for the ToB plugins (SERVER_DATA.md); the browser's plugins use the same numbers. */
final class ServerData
{
	static final int NYLO_DOOM_FIRST = 7900;
	static final int NYLO_DOOM_COUNT = 16;

	static final int PARTY_HIT_FIRST = 7920;
	static final int PARTY_HIT_COUNT = 8;

	private ServerData()
	{
	}

	static boolean isNyloDoom(int varp)
	{
		return varp >= NYLO_DOOM_FIRST && varp < NYLO_DOOM_FIRST + NYLO_DOOM_COUNT;
	}

	/** Bits 16-29: the serial, never 0 once written. */
	static int doomSerial(int value)
	{
		return (value >>> 16) & 0x3fff;
	}

	static int doomIndex(int value)
	{
		return value & 0xffff;
	}

	static boolean doomRevealed(int value)
	{
		return (value & (1 << 30)) != 0;
	}

	static boolean isPartyHit(int varp)
	{
		return varp >= PARTY_HIT_FIRST && varp < PARTY_HIT_FIRST + PARTY_HIT_COUNT;
	}

	/** Bits 22-29: the serial, never 0 once written. */
	static int hitSerial(int value)
	{
		return (value >>> 22) & 0xff;
	}

	/** Bits 0-10: the attacker's player index. */
	static int hitIndex(int value)
	{
		return value & 0x7ff;
	}

	/** Bits 11-21: the damage they threw that tick, all their hits together. */
	static int hitDamage(int value)
	{
		return (value >>> 11) & 0x7ff;
	}
}
