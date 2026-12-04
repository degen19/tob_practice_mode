package net.runelite.client.plugins.tobpractice;

/** The varps the server sends for the ToB plugins (SERVER_DATA.md); the browser's plugins use the same numbers. */
final class ServerData
{
	static final int NYLO_DOOM_FIRST = 7900;
	static final int NYLO_DOOM_COUNT = 16;

	static final int PARTY_HIT_FIRST = 7920;
	static final int PARTY_HIT_COUNT = 8;
	static final int PARTY_SPEC_FIRST = 7930;
	static final int PARTY_SPEC_TARGET_FIRST = 7940;
	static final int PARTY_SPEC_COUNT = 8;
	static final int PARTY_VENG_FIRST = 7950;
	static final int PARTY_VENG_COUNT = 5;
	static final int PARTY_PING_FIRST = 7960;
	static final int PARTY_PING_FROM_FIRST = 7970;
	static final int PARTY_PING_COUNT = 8;
	/** tob_room_attempt: changes each time the room starts over (Restart room, or put back after a death). */
	static final int ROOM_ATTEMPT = 7980;
	/** tob_ping:ping, interface 1135 component 1 (0 is its root): the button a ping clicks. */
	static final int TOB_PING_COMPONENT = (1135 << 16) | 1;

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

	static boolean isPartySpec(int varp)
	{
		return varp >= PARTY_SPEC_FIRST && varp < PARTY_SPEC_FIRST + PARTY_SPEC_COUNT;
	}

	/** A spec varp: bits 0-10 the attacker, 11-21 the damage, 22-25 the weapon, 26-29 a serial (never 0). */
	static int specSerial(int value)
	{
		return (value >>> 26) & 0xf;
	}

	static int specIndex(int value)
	{
		return value & 0x7ff;
	}

	static int specDamage(int value)
	{
		return (value >>> 11) & 0x7ff;
	}

	static int specWeapon(int value)
	{
		return (value >>> 22) & 0xf;
	}

	/** Its target varp: bits 0-15 the NPC's index, or -1 if its serial (bits 16-19) isn't this spec's. */
	static int specTarget(int targetValue, int serial)
	{
		return ((targetValue >>> 16) & 0xf) == serial ? targetValue & 0xffff : -1;
	}

	static boolean isPartyVeng(int varp)
	{
		return varp >= PARTY_VENG_FIRST && varp < PARTY_VENG_FIRST + PARTY_VENG_COUNT;
	}

	/** A vengeance varp's player index, or -1 for none. */
	static int vengIndex(int value)
	{
		return value > 0 ? (value - 1) & 0x7ff : -1;
	}

	static boolean isPartyPingFrom(int varp)
	{
		return varp >= PARTY_PING_FROM_FIRST && varp < PARTY_PING_FROM_FIRST + PARTY_PING_COUNT;
	}

	/** A ping sender varp's serial (bits 11-18), 0 if never written. */
	static int pingSerial(int from)
	{
		return (from >>> 11) & 0xff;
	}

	static int pingIndex(int from)
	{
		return from & 0x7ff;
	}

	static int pingX(int tile)
	{
		return tile & 0x3fff;
	}

	static int pingY(int tile)
	{
		return (tile >>> 14) & 0x3fff;
	}

	static int pingPlane(int tile)
	{
		return (tile >>> 28) & 0x3;
	}

	/** A scene coordinate as one of the ping button's 256 slots (a ping is op 1 on slot x, then op 2 on slot y). */
	static int pingSlot(int sceneCoord)
	{
		return sceneCoord & 0xff;
	}
}
