package net.runelite.client.plugins.tobpractice;

/** The varps the server sends for the ToB plugins (SERVER_DATA.md); the browser's plugins use the same numbers. */
final class ServerData
{
	static final int NYLO_DOOM_FIRST = 7900;
	static final int NYLO_DOOM_COUNT = 16;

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
}
