package net.runelite.client.plugins.tobpractice;

import com.google.inject.Provides;
import java.util.Arrays;
import java.util.Set;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.GameState;
import net.runelite.api.GraphicsObject;
import net.runelite.api.MenuEntry;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.Renderable;
import net.runelite.api.MenuAction;
import net.runelite.api.Tile;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.Actor;
import net.runelite.api.ChatMessageType;
import net.runelite.api.events.AnimationChanged;
import net.runelite.api.events.BeforeRender;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.NpcChanged;
import net.runelite.api.events.OverheadTextChanged;
import net.runelite.api.events.ScriptCallbackEvent;
import net.runelite.client.chat.ChatColorType;
import net.runelite.client.chat.ChatMessageBuilder;
import net.runelite.client.chat.ChatMessageManager;
import net.runelite.client.chat.QueuedMessage;
import net.runelite.client.util.Text;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.events.NpcDespawned;
import net.runelite.api.events.NpcSpawned;
import net.runelite.api.events.PostMenuSort;
import net.runelite.api.events.VarbitChanged;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.callback.RenderCallback;
import net.runelite.client.callback.RenderCallbackManager;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.SpriteManager;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.ui.overlay.infobox.InfoBoxManager;
import net.runelite.client.input.KeyManager;
import net.runelite.client.util.ColorUtil;
import net.runelite.client.util.HotkeyListener;
import net.runelite.client.util.ImageUtil;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;

/**
 * The ToB Practice server's own plugin, bundled by the launcher: the features that need data only this server sends
 * (web/runelite-plugin/SERVER_DATA.md). Nylo Death Indicators: when any raider throws an attack that will kill a
 * nylocas, it's marked dead (NPC.setDead, which Nyloer reads) and no longer drawn or clicked on this screen.
 * Predicted Hits: the damage each raider (or bot) throws on a tick shows over their head as their XP drop comes.
 * Special Attack Counter: every raider's specs on the boss, counted per weapon in infoboxes, with spec drops.
 * Room Timers: ToB QoL's room times and splits, which start over on the server's Restart room; while on, ToB QoL's
 * own room times are hidden.
 * Party: Party's vengeance icon over every raider who has it up, and its tile pings, sent as a click on the raid's
 * tob_ping button and drawn for everyone in the room.
 */
@PluginDescriptor(
	name = "ToB Practice",
	description = "ToB Practice server features: Nylo Death Indicators, Predicted Hits, the raid's spec counter, vengeance, tile pings and room timers",
	tags = {"tob", "theatre", "nylo", "nylocas", "death", "indicators", "predicted", "hit", "party", "vengeance", "ping"}
)
public class TobPracticePlugin extends Plugin
{
	/** The lobby's floor template on the server (TobLobby.FLOOR_ZONE_X, FLOOR_ZONE_Z, SIZE_ZONES). */
	private static final int LOBBY_CHUNK_X = 320;
	private static final int LOBBY_CHUNK_Y = 1600;
	private static final int LOBBY_CHUNKS = 6;

	/** TOB_NYLOCAS_DEATH_{MELEE,RANGED,MAGIC}_{STANDARD,DETONATE}. */
	private static final Set<Integer> NYLO_DEATH_SPOTANIMS = Set.of(1562, 1563, 1564, 1565, 1566, 1567);

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private RenderCallbackManager renderCallbackManager;

	@Inject
	private TobPracticeConfig config;

	@Inject
	private OverlayManager overlayManager;

	@Inject
	private PredictedHitsOverlay predictedHitsOverlay;

	@Inject
	private PartyStatusOverlay partyStatusOverlay;

	@Inject
	private PartyPingOverlay partyPingOverlay;

	@Inject
	private KeyManager keyManager;

	@Inject
	private ChatMessageManager chatMessageManager;

	@Inject
	private net.runelite.client.Notifier notifier;

	private DrainBox drainBox;
	/** RuneLite's own Special Attack Counter's outputs, hidden while ours are on: without a party it only sees yours. */
	private static final Set<String> SPECIAL_COUNTER_CLASSES = Set.of(
		"net.runelite.client.plugins.specialcounter.SpecialCounter", "net.runelite.client.plugins.specialcounter.PercentageInfobox");
	private static final String SPECIAL_COUNTER_DROPS = "net.runelite.client.plugins.specialcounter.PlayerInfoDropOverlay";

	@Inject
	private RoomTimeOverlay roomTimeOverlay;

	/** TOB_CLIENT_WAVEPROGRESS_TYPE: 0 while no fight is on, 1 in a fight, 2 while the boss can't be hurt. */
	private static final int TOB_CLIENT_WAVEPROGRESS_TYPE = 6447;
	/** The sender our room-time chat lines carry, so ToB QoL's copies can be told from ours and hidden. */
	private static final String ROOM_TIMES_SENDER = "ToB Practice";
	/** ToB QoL's room-time outputs, hidden while ours are on so the times don't show twice. */
	private static final Set<String> TOB_QOL_TIME_CLASSES = Set.of(
		"com.tobqol.timetracking.RoomTimeOverlay", "com.tobqol.timetracking.RoomInfoBox", "com.tobqol.timetracking.TotalTimeInfoBox");
	/** ToB QoL's room-time chat lines, tags stripped: a split line or a "Room Complete" line. */
	private static final java.util.regex.Pattern TOB_QOL_TIME_LINE = java.util.regex.Pattern.compile(
		"^((70%|50%|30%|Waves|Cleanup|Boss|66%|33%|Exhumeds|Screech|P1|Reds|P2|Down \\d+) - \\d+:\\d{2}\\.\\d"
			+ "|(Maiden|Bloat|Nylocas|Sotetseg|Xarpus|Verzik) - Room Complete - )");

	private final RoomTimers roomTimers = new RoomTimers(new RoomTimers.Host()
	{
		@Override
		public int tick()
		{
			return client.getTickCount();
		}

		@Override
		public RoomTimers.Settings settings()
		{
			return timerSettings;
		}

		@Override
		public Iterable<int[]> playerRealTiles()
		{
			List<int[]> out = new ArrayList<>();
			for (Player p : client.getTopLevelWorldView().players())
			{
				if (p != null && p.getLocalLocation() != null)
				{
					WorldPoint real = WorldPoint.fromLocalInstance(client, p.getLocalLocation());
					out.add(new int[]{real.getX(), real.getY()});
				}
			}
			return out;
		}

		@Override
		public void sendChat(List<String[]> parts)
		{
			ChatMessageBuilder builder = new ChatMessageBuilder();
			for (String[] part : parts)
			{
				if (!part[0].isEmpty())
				{
					builder.append(Color.RED, part[0]);
				}
				builder.append(ChatColorType.NORMAL).append(part[1]);
			}
			chatMessageManager.queue(QueuedMessage.builder().type(ChatMessageType.GAMEMESSAGE).sender(ROOM_TIMES_SENDER)
				.runeLiteFormattedMessage(builder.build()).build());
		}
	});

	private final RoomTimers.Settings timerSettings = new RoomTimers.Settings()
	{
		@Override
		public TimeDisplayType displayRoomTimes()
		{
			return config.displayRoomTimes();
		}

		@Override
		public boolean displayTimeSplits()
		{
			return config.displayTimeSplits();
		}

		@Override
		public boolean roomTimeValidation()
		{
			return config.roomTimeValidation();
		}

		@Override
		public boolean displayTotalTime()
		{
			return config.displayTotalTime();
		}

		@Override
		public boolean trackDowns()
		{
			return config.trackDowns();
		}
	};

	private final List<RoomTimeInfoBox> roomBoxes = new ArrayList<>();
	private String roomBoxesShown = "";
	private final Set<Long> hiddenTobQolLines = new java.util.HashSet<>();

	/** TOB_CLIENT_PARTYSTATUS: 2 while in the raid, the raiders the server takes pings from. */
	private static final int TOB_CLIENT_PARTYSTATUS = 6440;
	private static final int IN_RAID = 2;
	private static final int SPECTATING = 3;
	/** The sound PartyPlugin plays on a ping. */
	private static final int PING_SOUND = 3790;

	static final class TilePing
	{
		final WorldPoint point;
		final Color color;
		final long created = System.nanoTime();
		int alpha = 255;

		TilePing(WorldPoint point, Color color)
		{
			this.point = point;
			this.color = color;
		}
	}

	private final List<TilePing> pendingPings = Collections.synchronizedList(new ArrayList<>());
	private boolean pingHotkeyPressed;
	private final HotkeyListener pingHotkeyListener = new HotkeyListener(() -> config.pingHotkey())
	{
		@Override
		public void hotkeyPressed()
		{
			pingHotkeyPressed = true;
		}

		@Override
		public void hotkeyReleased()
		{
			pingHotkeyPressed = false;
		}
	};

	private final PredictedHits predictedHits = new PredictedHits();

	@Inject
	private InfoBoxManager infoBoxManager;

	@Inject
	private ItemManager itemManager;

	@Inject
	private SpriteManager spriteManager;

	@Inject
	private SpecDropOverlay specDropOverlay;

	private final SpecCounters specCounters = new SpecCounters();
	private final Map<Integer, SpecCounterBox> specBoxes = new HashMap<>();
	private final Map<Integer, Integer> specLastValues = new HashMap<>();
	/** SpriteID for the spec drop's text background (SpecialCounterPlugin's). */
	private static final int SPEC_DROP_BACKGROUND = 1358;
	private static final int SPEC_DROP_IMAGE_SIZE = 24;

	private final NyloDooms dooms = new NyloDooms();
	private final RenderCallback renderCallback = new RenderCallback()
	{
		@Override
		public boolean addEntity(Renderable renderable, boolean drawingUi)
		{
			return shouldDraw(renderable);
		}
	};

	@Provides
	TobPracticeConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(TobPracticeConfig.class);
	}

	@Override
	protected void startUp()
	{
		renderCallbackManager.register(renderCallback);
		overlayManager.add(predictedHitsOverlay);
		overlayManager.add(specDropOverlay);
		overlayManager.add(partyStatusOverlay);
		overlayManager.add(partyPingOverlay);
		overlayManager.add(roomTimeOverlay);
		keyManager.registerKeyListener(pingHotkeyListener);
		clientThread.invoke(this::baseline);
	}

	@Override
	protected void shutDown()
	{
		renderCallbackManager.unregister(renderCallback);
		overlayManager.remove(predictedHitsOverlay);
		overlayManager.remove(specDropOverlay);
		overlayManager.remove(partyStatusOverlay);
		overlayManager.remove(partyPingOverlay);
		overlayManager.remove(roomTimeOverlay);
		clientThread.invoke(() ->
		{
			roomTimers.reset();
			syncRoomBoxes();
		});
		keyManager.unregisterKeyListener(pingHotkeyListener);
		pingHotkeyPressed = false;
		pendingPings.clear();
		clientThread.invoke(this::clearSpecs);
		clientThread.invoke(this::reviveAll);
	}

	private void baseline()
	{
		dooms.clear();
		for (int i = 0; i < ServerData.NYLO_DOOM_COUNT; i++)
		{
			int varp = ServerData.NYLO_DOOM_FIRST + i;
			dooms.baseline(varp, client.getVarpValue(varp));
		}
		specLastValues.clear();
		for (int i = 0; i < ServerData.PARTY_SPEC_COUNT; i++)
		{
			int varp = ServerData.PARTY_SPEC_FIRST + i;
			specLastValues.put(varp, client.getVarpValue(varp));
		}
		predictedHits.clear();
		for (int i = 0; i < ServerData.PARTY_HIT_COUNT; i++)
		{
			int varp = ServerData.PARTY_HIT_FIRST + i;
			predictedHits.baseline(varp, client.getVarpValue(varp));
		}
	}

	PredictedHits predictedHits()
	{
		return predictedHits;
	}

	List<TilePing> pendingPings()
	{
		return pendingPings;
	}

	/** PartyPlugin.onTilePing: a ping pair's sender varp changed, its tile already written. */
	private void onPingVarp(int varp, int from)
	{
		if (ServerData.pingSerial(from) == 0 || !config.pings())
		{
			return;
		}
		int tile = client.getVarpValue(varp - ServerData.PARTY_PING_FROM_FIRST + ServerData.PARTY_PING_FIRST);
		WorldPoint point = new WorldPoint(ServerData.pingX(tile), ServerData.pingY(tile), ServerData.pingPlane(tile));
		Player pinger = client.getTopLevelWorldView().players().byIndex(ServerData.pingIndex(from));
		Color color = pinger != null && pinger.getName() != null ? ColorUtil.fromObject(pinger.getName()) : Color.RED;
		pendingPings.add(new TilePing(point, color));
		if (config.pingSounds() && point.getPlane() == client.getTopLevelWorldView().getPlane()
			&& WorldPoint.isInScene(client.getTopLevelWorldView(), point.getX(), point.getY()))
		{
			client.playSoundEffect(PING_SOUND);
		}
	}

	/**
	 * The lobby floats in a black void: after the Skybox plugin has picked its colour for this frame (from where it
	 * thinks the instance is, which differs between worlds), set it back to black while the player is in the lobby.
	 */
	@Subscribe(priority = -10)
	public void onBeforeRender(BeforeRender event)
	{
		if (inLobby())
		{
			client.setSkyboxColor(0);
		}
	}

	private boolean inLobby()
	{
		if (client.getLocalPlayer() == null || !client.getTopLevelWorldView().isInstance())
		{
			return false;
		}
		LocalPoint lp = client.getLocalPlayer().getLocalLocation();
		int[][][] chunks = client.getTopLevelWorldView().getInstanceTemplateChunks();
		int plane = client.getTopLevelWorldView().getPlane();
		int cx = lp.getSceneX() >> 3;
		int cy = lp.getSceneY() >> 3;
		if (chunks == null || cx < 0 || cy < 0 || cx >= chunks[plane].length || cy >= chunks[plane][cx].length)
		{
			return false;
		}
		int chunk = chunks[plane][cx][cy];
		int tx = chunk >> 14 & 0x3FF;
		int ty = chunk >> 3 & 0x7FF;
		return tx >= LOBBY_CHUNK_X && tx < LOBBY_CHUNK_X + LOBBY_CHUNKS && ty >= LOBBY_CHUNK_Y && ty < LOBBY_CHUNK_Y + LOBBY_CHUNKS;
	}

	/** PartyPlugin.onMenuOptionClicked: with the ping hotkey held, a click on a tile pings it instead. */
	@Subscribe
	public void onMenuOptionClicked(MenuOptionClicked event)
	{
		if (event.getParam1() == ServerData.TOB_PING_COMPONENT && event.getMenuAction() == MenuAction.CC_OP)
		{
			return;
		}
		if (!pingHotkeyPressed || client.isMenuOpen() || !config.pings()
			|| client.getVarbitValue(TOB_CLIENT_PARTYSTATUS) != IN_RAID)
		{
			return;
		}
		Tile tile = client.getTopLevelWorldView().getSelectedSceneTile();
		if (tile == null)
		{
			return;
		}
		boolean walkHere = false;
		for (MenuEntry entry : client.getMenu().getMenuEntries())
		{
			if (entry != null && "walk here".equalsIgnoreCase(entry.getOption()))
			{
				walkHere = true;
			}
		}
		if (!walkHere)
		{
			return;
		}
		event.consume();
		int x = ServerData.pingSlot(tile.getSceneLocation().getX());
		int y = ServerData.pingSlot(tile.getSceneLocation().getY());
		clientThread.invokeLater(() ->
		{
			client.menuAction(x, ServerData.TOB_PING_COMPONENT, MenuAction.CC_OP, 1, -1, "", "");
			client.menuAction(y, ServerData.TOB_PING_COMPONENT, MenuAction.CC_OP, 2, -1, "", "");
		});
	}

	/** The player indices of the raiders with vengeance up (tob_party_veng_*). */
	Set<Integer> vengeance()
	{
		Set<Integer> out = new java.util.HashSet<>();
		if (client.getGameState() != GameState.LOGGED_IN)
		{
			return out;
		}
		for (int i = 0; i < ServerData.PARTY_VENG_COUNT; i++)
		{
			int index = ServerData.vengIndex(client.getVarpValue(ServerData.PARTY_VENG_FIRST + i));
			if (index >= 0)
			{
				out.add(index);
			}
		}
		return out;
	}

	private void reviveAll()
	{
		for (int index : dooms.doomed())
		{
			NPC npc = client.getTopLevelWorldView().npcs().byIndex(index);
			if (npc != null)
			{
				npc.setDead(false);
			}
		}
		baseline();
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		GameState state = event.getGameState();
		if (state == GameState.LOGIN_SCREEN || state == GameState.HOPPING)
		{
			dooms.clear();
			predictedHits.clear();
			clearSpecs();
			roomTimers.reset();
			syncRoomBoxes();
		}
		else if (state == GameState.LOGGED_IN && dooms.isEmpty())
		{
			baseline();
		}
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (!event.getGroup().equals(TobPracticeConfig.GROUP))
		{
			return;
		}
		if (!config.nyloDeathIndicators())
		{
			clientThread.invoke(this::reviveAll);
		}
		if (event.getKey().equals("displayTimeSplits"))
		{
			clientThread.invoke(() -> roomTimers.onSplitsShownChanged(config.displayTimeSplits()));
		}
		clientThread.invoke(() ->
		{
			specBoxes.values().forEach(infoBoxManager::removeInfoBox);
			specBoxes.clear();
			if (drainBox != null)
			{
				infoBoxManager.removeInfoBox(drainBox);
				drainBox = null;
			}
			syncSpecBoxes();
			roomBoxesShown = null;
			syncRoomBoxes();
		});
	}

	@Subscribe
	public void onVarbitChanged(VarbitChanged event)
	{
		int varp = event.getVarpId();
		if (event.getVarbitId() != -1)
		{
			return;
		}
		if (ServerData.isPartySpec(varp))
		{
			onSpecVarp(varp, event.getValue());
			return;
		}
		if (varp == ServerData.ROOM_ATTEMPT)
		{
			clearSpecs();
			reviveAll();
			roomTimers.restartRoom();
			syncRoomBoxes();
			return;
		}
		if (ServerData.isPartyPingFrom(varp))
		{
			onPingVarp(varp, event.getValue());
			return;
		}
		if (ServerData.isPartyHit(varp))
		{
			int index = predictedHits.apply(varp, event.getValue(), System.currentTimeMillis());
			Player local = client.getLocalPlayer();
			if (index != -1 && !config.predictedHitsShowOwn() && local != null && local.getId() == index)
			{
				predictedHits.forget(index);
			}
			return;
		}
		if (!ServerData.isNyloDoom(varp))
		{
			return;
		}
		int index = dooms.apply(varp, event.getValue());
		if (index == NyloDooms.UNCHANGED || !config.nyloDeathIndicators())
		{
			return;
		}
		NPC npc = client.getTopLevelWorldView().npcs().byIndex(index);
		if (npc != null)
		{
			npc.setDead(dooms.isDoomed(index));
		}
	}

	/** A doom can come before its nylocas is in view (a despawn clears it, so this is the same one). */
	@Subscribe
	public void onNpcSpawned(NpcSpawned event)
	{
		NPC npc = event.getNpc();
		int status = client.getVarbitValue(TOB_CLIENT_PARTYSTATUS);
		if (status == IN_RAID || status == SPECTATING)
		{
			roomTimers.setRegion(currentRegion(), instanceKey());
		}
		WorldPoint real = npc.getLocalLocation() == null ? null : WorldPoint.fromLocalInstance(client, npc.getLocalLocation());
		roomTimers.onNpcSpawned(npc.getIndex(), npc.getId(), npc.getName(), real == null ? 0 : real.getX(), real == null ? 0 : real.getY());
		if (dooms.isDoomed(npc.getIndex()) && config.nyloDeathIndicators())
		{
			npc.setDead(true);
		}
	}

	@Subscribe
	public void onNpcDespawned(NpcDespawned event)
	{
		roomTimers.onNpcDespawned(event.getNpc().getIndex(), event.getNpc().getId());
		if (event.getNpc().isDead() && specCounters.npcDied(event.getNpc().getIndex()))
		{
			syncSpecBoxes();
		}
		dooms.forget(event.getNpc().getIndex());
	}

	/** A spec varp changed: its target was written just before it, in the same tick. */
	private void onSpecVarp(int varp, int value)
	{
		Integer last = specLastValues.put(varp, value);
		int serial = ServerData.specSerial(value);
		if (last == null || last == value || serial == 0)
		{
			return;
		}
		int weapon = ServerData.specWeapon(value);
		int target = ServerData.specTarget(client.getVarpValue(varp - ServerData.PARTY_SPEC_FIRST + ServerData.PARTY_SPEC_TARGET_FIRST), serial);
		if (target == -1 || !SpecialWeapons.valid(weapon))
		{
			return;
		}
		int index = ServerData.specIndex(value);
		int damage = ServerData.specDamage(value);
		SpecCounters.Counter counter = specCounters.add(weapon, damage, target, who(index));
		syncSpecBoxes();
		int threshold = threshold(weapon);
		if (counter != null && config.specCounter() && threshold > 0 && counter.count >= threshold)
		{
			notifier.notify(config.thresholdNotification(), SpecialWeapons.thresholdMessage(weapon));
		}
		if (damage > 0 ? config.specDrops() : config.specDropMisses())
		{
			BufferedImage image = ImageUtil.resizeImage(itemManager.getImage(SpecialWeapons.ITEMS[weapon]), SPEC_DROP_IMAGE_SIZE, SPEC_DROP_IMAGE_SIZE);
			BufferedImage background = spriteManager.getSprite(SPEC_DROP_BACKGROUND, 0);
			specDropOverlay.add(new SpecDropOverlay.Drop(index, String.valueOf(damage), image, background, client.getGameCycle()));
		}
	}

	/** "You" for yourself (SpecialCounter's tooltip), else the raider's name. */
	private String who(int index)
	{
		Player local = client.getLocalPlayer();
		if (local != null && local.getId() == index)
		{
			return "You";
		}
		Player p = client.getTopLevelWorldView().players().byIndex(index);
		return p != null && p.getName() != null ? p.getName() : "Player " + index;
	}

	/** An infobox per counter (while the infobox setting is on), each at its count. */
	private void syncSpecBoxes()
	{
		Map<Integer, SpecCounters.Counter> counters = config.specCounter() ? specCounters.counters() : Map.of();
		specBoxes.entrySet().removeIf(e ->
		{
			if (counters.containsKey(e.getKey()))
			{
				return false;
			}
			infoBoxManager.removeInfoBox(e.getValue());
			return true;
		});
		int drainWeapon = config.specCounter() && config.defenceDrainInfobox() ? specCounters.drainWeapon() : -1;
		if (drainWeapon == -1 && drainBox != null)
		{
			infoBoxManager.removeInfoBox(drainBox);
			drainBox = null;
		}
		else if (drainWeapon != -1 && drainBox == null)
		{
			// made before the draining weapon's own counter box, as RuneLite's PercentageInfobox is
			drainBox = new DrainBox(itemManager.getImage(SpecialWeapons.ITEMS[drainWeapon]), this, specCounters);
			infoBoxManager.addInfoBox(drainBox);
		}
		for (SpecCounters.Counter c : counters.values())
		{
			SpecCounterBox box = specBoxes.get(c.weapon);
			if (box == null)
			{
				box = new SpecCounterBox(itemManager.getImage(SpecialWeapons.ITEMS[c.weapon]), this, c, threshold(c.weapon));
				specBoxes.put(c.weapon, box);
				infoBoxManager.addInfoBox(box);
			}
			box.setCount(c.count);
		}
	}

	private void clearSpecs()
	{
		specCounters.clear();
		syncSpecBoxes();
		specDropOverlay.clear();
	}

	/** The threshold set for that weapon (RuneLite's per-weapon thresholds), 0 for none. */
	private int threshold(int weapon)
	{
		switch (weapon)
		{
			case 0: return config.dragonWarhammerThreshold();
			case 1: return config.arclightThreshold();
			case 2: return config.darklightThreshold();
			case 3: return config.bandosGodswordThreshold();
			case 7: return config.bulwarkThreshold();
			case 10: return config.elderMaulThreshold();
			case 12: return config.emberlightThreshold();
			case 13: return config.ayakThreshold();
			default: return 0;
		}
	}

	RoomTimers roomTimers()
	{
		return roomTimers;
	}

	boolean inRaid()
	{
		int status = client.getVarbitValue(TOB_CLIENT_PARTYSTATUS);
		return status == IN_RAID || status == SPECTATING;
	}

	/** The ToB room the local player stands in, by the region its instance was copied from; -1 outside one. */
	private int currentRegion()
	{
		Player local = client.getLocalPlayer();
		if (local == null || local.getLocalLocation() == null || !client.getTopLevelWorldView().isInstance())
		{
			return -1;
		}
		int region = WorldPoint.fromLocalInstance(client, local.getLocalLocation()).getRegionID();
		return RoomTimers.REGIONS.contains(region) ? region : -1;
	}

	private String instanceKey()
	{
		return client.getTopLevelWorldView().getBaseX() + "," + client.getTopLevelWorldView().getBaseY();
	}

	@Subscribe
	public void onGameTick(GameTick event)
	{
		if (client.getVarbitValue(TOB_CLIENT_PARTYSTATUS) <= 1)
		{
			roomTimers.reset();
		}
		else
		{
			roomTimers.setRegion(currentRegion(), instanceKey());
			roomTimers.onGameTick(client.getVarbitValue(TOB_CLIENT_WAVEPROGRESS_TYPE));
		}
		syncRoomBoxes();
		hideTobQolTimes();
		hideSpecialCounter();
	}

	/** While our spec counter or drops are on, RuneLite's own counter's infoboxes and drops go, so specs show once. */
	private void hideSpecialCounter()
	{
		if (config.specCounter())
		{
			infoBoxManager.removeIf(b -> SPECIAL_COUNTER_CLASSES.contains(b.getClass().getName()));
		}
		if (config.specDrops() || config.specDropMisses())
		{
			overlayManager.removeIf(o -> o.getClass().getName().equals(SPECIAL_COUNTER_DROPS));
		}
	}

	@Subscribe
	public void onNpcChanged(NpcChanged event)
	{
		roomTimers.onNpcChanged(event.getNpc().getId(), event.getNpc().getName());
	}

	@Subscribe
	public void onAnimationChanged(AnimationChanged event)
	{
		Actor actor = event.getActor();
		if (actor instanceof NPC)
		{
			roomTimers.onAnimation(actor.getAnimation(), actor.getName());
		}
		else if (actor instanceof Player)
		{
			roomTimers.onAnimation(actor.getAnimation(), null);
		}
	}

	@Subscribe
	public void onOverheadTextChanged(OverheadTextChanged event)
	{
		if (event.getActor() instanceof NPC)
		{
			roomTimers.onOverheadText(event.getActor().getName());
		}
	}

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		if (event.getType() != ChatMessageType.GAMEMESSAGE)
		{
			return;
		}
		String stripped = Text.removeTags(event.getMessage());
		if (config.displayRoomTimes() != TimeDisplayType.OFF && !ROOM_TIMES_SENDER.equals(event.getSender())
			&& TOB_QOL_TIME_LINE.matcher(stripped).find() && event.getMessageNode() != null)
		{
			hiddenTobQolLines.add((long) event.getMessageNode().getId());
			clientThread.invokeLater(client::refreshChat);
			return;
		}
		roomTimers.onChatMessage(stripped);
	}

	/** Hides ToB QoL's copies of our room-time chat lines, as RuneLite's Chat Filter hides a line. */
	@Subscribe
	public void onScriptCallbackEvent(ScriptCallbackEvent event)
	{
		if (!"chatFilterCheck".equals(event.getEventName()) || hiddenTobQolLines.isEmpty())
		{
			return;
		}
		int[] intStack = client.getIntStack();
		int size = client.getIntStackSize();
		if (hiddenTobQolLines.contains((long) intStack[size - 1]))
		{
			intStack[size - 3] = 0;
		}
	}

	/** While our room times are on, ToB QoL's live overlay and room infoboxes go, so the times show once. */
	private void hideTobQolTimes()
	{
		if (config.displayRoomTimes() == TimeDisplayType.OFF)
		{
			return;
		}
		overlayManager.removeIf(o -> TOB_QOL_TIME_CLASSES.contains(o.getClass().getName()));
		infoBoxManager.removeIf(b -> TOB_QOL_TIME_CLASSES.contains(b.getClass().getName()));
	}

	/** Our room infoboxes, rebuilt when what they'd show changes. */
	private void syncRoomBoxes()
	{
		List<RoomTimers.Box> boxes = new ArrayList<>();
		if (config.displayRoomTimes().isInfobox())
		{
			boxes.addAll(roomTimers.infoBoxes);
			if (roomTimers.totalBox != null && config.displayTotalTime())
			{
				boxes.add(roomTimers.totalBox);
			}
		}
		StringBuilder key = new StringBuilder();
		for (RoomTimers.Box b : boxes)
		{
			key.append(b.name).append('|').append(b.text).append('|').append(b.tooltip).append('\n');
		}
		if (key.toString().equals(roomBoxesShown))
		{
			return;
		}
		roomBoxesShown = key.toString();
		roomBoxes.forEach(infoBoxManager::removeInfoBox);
		roomBoxes.clear();
		for (RoomTimers.Box b : boxes)
		{
			RoomTimeInfoBox box = new RoomTimeInfoBox(itemManager.getImage(b.image), this, b);
			roomBoxes.add(box);
			infoBoxManager.addInfoBox(box);
		}
	}

	@Subscribe
	public void onPostMenuSort(PostMenuSort event)
	{
		if (dooms.isEmpty() || !config.nyloDeathIndicators())
		{
			return;
		}
		MenuEntry[] entries = client.getMenu().getMenuEntries();
		MenuEntry[] kept = Arrays.stream(entries)
			.filter(e -> e.getNpc() == null || !dooms.isDoomed(e.getNpc().getIndex()))
			.toArray(MenuEntry[]::new);
		if (kept.length != entries.length)
		{
			client.getMenu().setMenuEntries(kept);
		}
	}

	private boolean shouldDraw(Renderable renderable)
	{
		if (!config.nyloDeathIndicators())
		{
			return true;
		}
		if (renderable instanceof NPC)
		{
			return !dooms.isDoomed(((NPC) renderable).getIndex());
		}
		if (renderable instanceof GraphicsObject)
		{
			return !NYLO_DEATH_SPOTANIMS.contains(((GraphicsObject) renderable).getId());
		}
		return true;
	}
}
