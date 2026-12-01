package net.runelite.client.plugins.tobpractice;

import com.google.inject.Provides;
import java.util.Arrays;
import java.util.Set;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.GraphicsObject;
import net.runelite.api.MenuEntry;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.Renderable;
import net.runelite.api.MenuAction;
import net.runelite.api.Tile;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.GameStateChanged;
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
 * Party: Party's vengeance icon over every raider who has it up, and its tile pings, sent as a click on the raid's
 * tob_ping button and drawn for everyone in the room.
 */
@PluginDescriptor(
	name = "ToB Practice",
	description = "ToB Practice server features: Nylo Death Indicators, Predicted Hits, the raid's spec counter, vengeance and tile pings",
	tags = {"tob", "theatre", "nylo", "nylocas", "death", "indicators", "predicted", "hit", "party", "vengeance", "ping"}
)
public class TobPracticePlugin extends Plugin
{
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

	/** TOB_CLIENT_PARTYSTATUS: 2 while in the raid, the raiders the server takes pings from. */
	private static final int TOB_CLIENT_PARTYSTATUS = 6440;
	private static final int IN_RAID = 2;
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
		clientThread.invoke(() ->
		{
			specBoxes.values().forEach(infoBoxManager::removeInfoBox);
			specBoxes.clear();
			syncSpecBoxes();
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
		if (dooms.isDoomed(npc.getIndex()) && config.nyloDeathIndicators())
		{
			npc.setDead(true);
		}
	}

	@Subscribe
	public void onNpcDespawned(NpcDespawned event)
	{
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
		specCounters.add(weapon, damage, target, who(index));
		syncSpecBoxes();
		if (config.specDrops())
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
