package net.runelite.client.plugins.tobpractice;

/** ToB QoL's TimeDisplayType: where the room times go. */
public enum TimeDisplayType
{
	OFF("Off"),
	CHAT("Chat"),
	INFOBOX("Infobox"),
	LIVE_OVERLAY("Live Overlay"),
	CHAT_AND_INFOBOX("Chat & Infobox"),
	LIVE_OVERLAY_AND_CHAT("Live & Chat"),
	LIVE_OVERLAY_AND_INFOBOX("Live & Infobox"),
	ALL("ALL");

	private final String label;

	TimeDisplayType(String label)
	{
		this.label = label;
	}

	boolean isChat()
	{
		return this == CHAT || this == CHAT_AND_INFOBOX || this == LIVE_OVERLAY_AND_CHAT || this == ALL;
	}

	boolean isInfobox()
	{
		return this == INFOBOX || this == CHAT_AND_INFOBOX || this == LIVE_OVERLAY_AND_INFOBOX || this == ALL;
	}

	boolean isLiveOverlay()
	{
		return this == LIVE_OVERLAY || this == LIVE_OVERLAY_AND_CHAT || this == LIVE_OVERLAY_AND_INFOBOX || this == ALL;
	}

	@Override
	public String toString()
	{
		return label;
	}
}
