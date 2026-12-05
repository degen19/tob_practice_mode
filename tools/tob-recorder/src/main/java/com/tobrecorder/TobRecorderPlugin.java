package com.tobrecorder;

import com.google.gson.Gson;
import com.google.inject.Provides;
import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.inject.Inject;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Actor;
import net.runelite.api.ActorSpotAnim;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.CollisionData;
import net.runelite.api.DecorativeObject;
import net.runelite.api.DynamicObject;
import net.runelite.api.GameObject;
import net.runelite.api.GameState;
import net.runelite.api.GraphicsObject;
import net.runelite.api.GroundObject;
import net.runelite.api.HeadIcon;
import net.runelite.api.Hitsplat;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Player;
import net.runelite.api.PlayerComposition;
import net.runelite.api.Prayer;
import net.runelite.api.Point;
import net.runelite.api.Projectile;
import net.runelite.api.Skill;
import net.runelite.api.Tile;
import net.runelite.api.TileObject;
import net.runelite.api.WallObject;
import net.runelite.api.WorldView;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.ActorDeath;
import net.runelite.api.events.AnimationChanged;
import net.runelite.api.events.AreaSoundEffectPlayed;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.DecorativeObjectDespawned;
import net.runelite.api.events.DecorativeObjectSpawned;
import net.runelite.api.events.GameObjectDespawned;
import net.runelite.api.events.GameObjectSpawned;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.GraphicChanged;
import net.runelite.api.events.GraphicsObjectCreated;
import net.runelite.api.events.GroundObjectDespawned;
import net.runelite.api.events.GroundObjectSpawned;
import net.runelite.api.events.HitsplatApplied;
import net.runelite.api.events.InteractingChanged;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.events.NpcChanged;
import net.runelite.api.events.NpcDespawned;
import net.runelite.api.events.NpcSpawned;
import net.runelite.api.events.OverheadTextChanged;
import net.runelite.api.events.PlayerDespawned;
import net.runelite.api.events.PlayerSpawned;
import net.runelite.api.events.ProjectileMoved;
import net.runelite.api.events.SoundEffectPlayed;
import net.runelite.api.events.StatChanged;
import net.runelite.api.events.VarbitChanged;
import net.runelite.api.events.WallObjectDespawned;
import net.runelite.api.events.WallObjectSpawned;
import net.runelite.api.events.WidgetClosed;
import net.runelite.api.events.WidgetLoaded;
import net.runelite.api.kit.KitType;
import net.runelite.client.util.Text;
import net.runelite.client.RuneLite;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.input.KeyManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.util.HotkeyListener;

/**
 * Records Theatre of Blood raids: one JSON line per game tick with every event received since the previous tick plus
 * the full state of all NPCs and players, one file per raid. It interprets nothing; ids and timings are written raw
 * and worked out afterwards. Ported from raid-recorder's recording core, without its Fractured Archive helpers.
 *
 * <p>Lines: {@code start}, then a {@code scene} line for each room (map, objects, collision, the room's name), a
 * {@code tick} line every game tick, and {@code stop}. Positions come as {@code pos} (template coordinates, the same
 * in every raid) and {@code wpos} (raw world coordinates).
 */
@Slf4j
@PluginDescriptor(
	name = "ToB Recorder (full)",
	enabledByDefault = false,
	description = "Records every tick of your Theatre of Blood raids (NPCs, players, attacks, projectiles, hitsplats, objects) to JSONL files",
	tags = {"tob", "theatre", "record", "data"}
)
public class TobRecorderPlugin extends Plugin
{
	static final int FORMAT_VERSION = 1;
	/**
	 * The ToB Practice launcher starts RuneLite with its own credentials file, so this is how we know we're on one of our
	 * servers and not the real game: those recordings go in their own folder, named practice_*.
	 */
	static final boolean PRACTICE_SERVER = String.valueOf(System.getProperty("runelite.credentials.path")).startsWith("tob-practice");
	static final File OUTPUT_DIR = PRACTICE_SERVER
		? new File(new File(RuneLite.RUNELITE_DIR, "tob-recorder"), "practice-server")
		: new File(RuneLite.RUNELITE_DIR, "tob-recorder");

	/** Template region of each ToB room, for the room names in the file. */
	private static final Map<Integer, String> ROOMS = Map.of(
		12613, "Maiden", 13125, "Bloat", 13122, "Nylocas", 13123, "Sotetseg", 13379, "Sotetseg maze",
		12612, "Xarpus", 12611, "Verzik", 12867, "Loot");
	/** The ToB client varbits (party status and slots, wave progress), snapshotted at the start of each recording. */
	private static final int TOB_VARBIT_FIRST = 6440;
	private static final int TOB_VARBIT_LAST = 6449;
	private static final Skill[] COMBAT_SKILLS = {Skill.ATTACK, Skill.STRENGTH, Skill.DEFENCE, Skill.RANGED, Skill.MAGIC};

	// InventoryID.INVENTORY / InventoryID.EQUIPMENT
	private static final int INVENTORY_CONTAINER = 93;
	private static final int EQUIPMENT_CONTAINER = 94;
	// VarPlayer.SPECIAL_ATTACK_PERCENT
	private static final int VARP_SPECIAL_ATTACK = 300;

	private static final KitType[] EQUIPMENT_SLOTS = {
		KitType.HEAD, KitType.CAPE, KitType.AMULET, KitType.WEAPON, KitType.TORSO,
		KitType.SHIELD, KitType.LEGS, KitType.HANDS, KitType.BOOTS,
	};

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private TobRecorderConfig config;

	@Inject
	private Gson gson;

	@Inject
	private KeyManager keyManager;

	@Inject
	private OverlayManager overlayManager;

	@Inject
	private RecorderOverlay overlay;

	private ExecutorService writerThread;
	private RecordingWriter writer;

	@Getter
	private int recordedTicks;
	@Getter
	private int markers;

	// manual start via hotkey; records anywhere until stopped
	private boolean forcedOn;
	// manual stop inside an instance; auto-record resumes after leaving the instance
	private boolean suppressed;
	private boolean sceneDirty;
	private GameState lastGameState;
	// consecutive ticks outside a recordable instance; a recording stops after STOP_AFTER_TICKS
	private int ticksUnwanted;
	private static final int STOP_AFTER_TICKS = 3;

	// events received since the last tick line
	private final List<Map<String, Object>> events = new ArrayList<>();
	private final Map<Integer, Integer> knownNpcs = new HashMap<>();
	private final Map<String, List<Integer>> lastEquipment = new HashMap<>();
	private final Set<Projectile> seenProjectiles = Collections.newSetFromMap(new WeakHashMap<>());
	// the client re-sends unchanged animations (mostly players resetting to -1), only changes are logged
	private final Map<Actor, Integer> lastAnim = new WeakHashMap<>();
	private int[][][] lastCollision;

	private final HotkeyListener toggleListener = new HotkeyListener(() -> config.toggleHotkey())
	{
		@Override
		public void hotkeyPressed()
		{
			clientThread.invoke(TobRecorderPlugin.this::toggleRecording);
		}
	};

	private final HotkeyListener markerListener = new HotkeyListener(() -> config.markerHotkey())
	{
		@Override
		public void hotkeyPressed()
		{
			clientThread.invoke(TobRecorderPlugin.this::placeMarker);
		}
	};

	@Provides
	TobRecorderConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(TobRecorderConfig.class);
	}

	@Override
	protected void startUp()
	{
		writerThread = Executors.newSingleThreadExecutor(r ->
		{
			Thread t = new Thread(r, "tob-recorder-writer");
			t.setDaemon(true);
			return t;
		});
		overlayManager.add(overlay);
		keyManager.registerKeyListener(toggleListener);
		keyManager.registerKeyListener(markerListener);
	}

	@Override
	protected void shutDown()
	{
		keyManager.unregisterKeyListener(toggleListener);
		keyManager.unregisterKeyListener(markerListener);
		overlayManager.remove(overlay);
		stopRecording("plugin stopped");
		writerThread.shutdown();
		forcedOn = false;
		suppressed = false;
	}

	boolean isRecording()
	{
		return writer != null;
	}

	// ---------------------------------------------------------------- recording lifecycle

	private boolean shouldRecord()
	{
		if (client.getLocalPlayer() == null)
		{
			return false;
		}
		if (!client.getTopLevelWorldView().isInstance())
		{
			// leaving the instance ends both a manual start and a manual stop
			forcedOn = false;
			suppressed = false;
			return false;
		}
		if (forcedOn)
		{
			return true;
		}
		if (!config.autoRecord() || suppressed)
		{
			return false;
		}
		// a ToB room starts it; after that every room, and the walk between them, stays in the same file
		return writer != null || regionAllowed();
	}

	private boolean regionAllowed()
	{
		String filter = config.regionIds().trim();
		if (filter.isEmpty())
		{
			return false;
		}
		int region = currentTemplateRegion();
		for (String part : filter.split(","))
		{
			try
			{
				if (Integer.parseInt(part.trim()) == region)
				{
					return true;
				}
			}
			catch (NumberFormatException ignored)
			{
			}
		}
		return false;
	}

	private int currentTemplateRegion()
	{
		int[] p = tpl(client.getLocalPlayer().getWorldLocation());
		return p == null ? -1 : ((p[0] >> 6) << 8) | (p[1] >> 6);
	}

	private void startRecording()
	{
		if (!OUTPUT_DIR.exists() && !OUTPUT_DIR.mkdirs())
		{
			log.warn("Could not create {}", OUTPUT_DIR);
			return;
		}
		int region = currentTemplateRegion();
		String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"));
		File file = new File(OUTPUT_DIR, (PRACTICE_SERVER ? "practice_" : "tob_") + stamp + "_" + ROOMS.getOrDefault(region, "r" + region).replace(' ', '-') + ".jsonl");
		try
		{
			writer = new RecordingWriter(file, writerThread);
		}
		catch (IOException e)
		{
			log.warn("Could not open {}", file, e);
			return;
		}

		recordedTicks = 0;
		lastParty = new ArrayList<>();
		markers = 0;
		knownNpcs.clear();
		lastEquipment.clear();
		seenProjectiles.clear();
		sceneDirty = true;

		Map<String, Object> m = new LinkedHashMap<>();
		m.put("type", "start");
		m.put("format", FORMAT_VERSION);
		m.put("t", client.getTickCount());
		m.put("ms", System.currentTimeMillis());
		m.put("world", client.getWorld());
		m.put("self", client.getLocalPlayer().getName());
		m.put("region", region);
		m.put("raid", "tob");
		m.put("room", ROOMS.get(region));
		Map<String, Integer> varbits = new LinkedHashMap<>();
		for (int id = TOB_VARBIT_FIRST; id <= TOB_VARBIT_LAST; id++)
		{
			varbits.put(String.valueOf(id), client.getVarbitValue(id));
		}
		m.put("tobVarbits", varbits);
		m.put("inventory", items(client.getItemContainer(INVENTORY_CONTAINER)));
		m.put("equipment", items(client.getItemContainer(EQUIPMENT_CONTAINER)));
		writer.write(gson.toJson(m));
		chat("ToB Recorder: recording to " + file.getName());
	}

	private void stopRecording(String reason)
	{
		if (writer == null)
		{
			return;
		}
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("type", "stop");
		m.put("ms", System.currentTimeMillis());
		m.put("reason", reason);
		m.put("ticks", recordedTicks);
		writer.write(gson.toJson(m));
		writer.close();
		writer = null;
		lastCollision = null;
	}

	private void toggleRecording()
	{
		if (writer != null)
		{
			stopRecording("manual");
			forcedOn = false;
			suppressed = client.getTopLevelWorldView().isInstance();
			chat("ToB Recorder: stopped");
		}
		else if (!client.getTopLevelWorldView().isInstance())
		{
			chat("ToB Recorder: only records inside instances");
		}
		else
		{
			forcedOn = true;
			suppressed = false;
		}
	}

	private void placeMarker()
	{
		if (writer == null)
		{
			chat("ToB Recorder: not recording");
			return;
		}
		markers++;
		ev("marker").put("n", markers);
		chat("ToB Recorder: marker " + markers);
	}

	private void chat(String message)
	{
		if (client.getGameState() == GameState.LOGGED_IN)
		{
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", message, null);
		}
	}

	// ---------------------------------------------------------------- tick

	@Subscribe
	public void onGameTick(GameTick tick)
	{
		// room changes inside a raid are map loads; they must not end the recording.
		// Events keep buffering and go into the next tick line.
		if (client.getGameState() != GameState.LOGGED_IN)
		{
			return;
		}
		if (shouldRecord())
		{
			ticksUnwanted = 0;
			if (writer == null)
			{
				startRecording();
			}
		}
		else if (writer != null && ++ticksUnwanted >= STOP_AFTER_TICKS)
		{
			stopRecording("left instance");
		}
		if (writer == null)
		{
			events.clear();
			return;
		}

		WorldView wv = client.getTopLevelWorldView();
		if (sceneDirty)
		{
			writeScene(wv);
			sceneDirty = false;
		}
		else
		{
			diffCollision(wv);
		}

		for (Projectile p : client.getProjectiles())
		{
			recordProjectile(p);
		}

		List<Map<String, Object>> npcs = new ArrayList<>();
		for (NPC npc : wv.npcs())
		{
			npcs.add(npcState(npc));
		}
		List<Map<String, Object>> players = new ArrayList<>();
		for (Player player : wv.players())
		{
			players.add(playerState(player));
		}

		Map<String, Object> m = new LinkedHashMap<>();
		m.put("type", "tick");
		m.put("t", client.getTickCount());
		// server tick (varp 3079), robust to ticks merged by lag
		m.put("st", client.getVarpValue(3079));
		m.put("cyc", client.getGameCycle());
		m.put("ms", System.currentTimeMillis());
		m.put("fps", client.getFPS());
		if (!events.isEmpty())
		{
			m.put("ev", new ArrayList<>(events));
		}
		m.put("npcs", npcs);
		m.put("players", players);
		m.put("self", selfState());
		recordParty(m);
		writer.write(gson.toJson(m));
		recordedTicks++;
		events.clear();
	}

	private Map<String, Object> npcState(NPC npc)
	{
		Integer prevId = knownNpcs.put(npc.getIndex(), npc.getId());
		if (prevId == null || prevId != npc.getId())
		{
			npcInfo(npc);
		}

		Map<String, Object> m = new LinkedHashMap<>();
		m.put("i", npc.getIndex());
		m.put("id", npc.getId());
		NPCComposition transformed = npc.getTransformedComposition();
		if (transformed != null && transformed.getId() != npc.getId())
		{
			m.put("tid", transformed.getId());
		}
		actorState(m, npc);
		short[] overheads = npc.getOverheadSpriteIds();
		if (overheads != null)
		{
			List<Integer> icons = new ArrayList<>();
			for (short s : overheads)
			{
				if (s >= 0)
				{
					icons.add((int) s);
				}
			}
			if (!icons.isEmpty())
			{
				m.put("oh", icons);
			}
		}
		return m;
	}

	private void npcInfo(NPC npc)
	{
		Map<String, Object> e = ev("npc_info");
		e.put("i", npc.getIndex());
		e.put("id", npc.getId());
		e.put("name", npc.getName());
		e.put("combat", npc.getCombatLevel());
		NPCComposition c = npc.getComposition();
		if (c != null)
		{
			e.put("size", c.getSize());
			e.put("actions", c.getActions());
			e.put("stats", c.getStats());
		}
	}

	private Map<String, Object> playerState(Player player)
	{
		Map<String, Object> m = new LinkedHashMap<>();
		String name = player.getName();
		m.put("name", name);
		m.put("i", player.getId());
		actorState(m, player);
		HeadIcon prayer = player.getOverheadIcon();
		if (prayer != null)
		{
			m.put("pray", prayer.name());
		}
		if (player.getSkullIcon() != -1)
		{
			m.put("skull", player.getSkullIcon());
		}

		PlayerComposition comp = player.getPlayerComposition();
		if (comp != null && name != null)
		{
			List<Integer> eq = new ArrayList<>(EQUIPMENT_SLOTS.length);
			for (KitType slot : EQUIPMENT_SLOTS)
			{
				eq.add(comp.getEquipmentId(slot));
			}
			if (!eq.equals(lastEquipment.put(name, eq)))
			{
				m.put("eq", eq);
			}
		}
		return m;
	}

	private void actorState(Map<String, Object> m, Actor a)
	{
		putPos(m, a.getWorldLocation());
		// where the client is drawing it this tick (its model's centre, mid-slide while it moves), in template tiles
		LocalPoint drawn = a.getLocalLocation();
		if (drawn != null)
		{
			WorldPoint dt = WorldPoint.fromLocalInstance(client, drawn, a.getWorldLocation().getPlane());
			if (dt != null)
			{
				double fx = ((drawn.getX() & 127) - 64) / 128.0;
				double fy = ((drawn.getY() & 127) - 64) / 128.0;
				m.put("draw", new double[]{Math.round((dt.getX() + fx) * 100) / 100.0, Math.round((dt.getY() + fy) * 100) / 100.0});
			}
		}
		m.put("ori", a.getOrientation());
		if (a.getAnimation() != -1)
		{
			m.put("anim", a.getAnimation());
		}
		m.put("pose", a.getPoseAnimation());
		if (a.getAnimation() != -1)
		{
			m.put("af", a.getAnimationFrame());
		}
		m.put("pf", a.getPoseAnimationFrame());
		if (a.getHealthRatio() >= 0)
		{
			m.put("hp", new int[]{a.getHealthRatio(), a.getHealthScale()});
		}
		Object target = ref(a.getInteracting());
		if (target != null)
		{
			m.put("tgt", target);
		}
		List<Integer> spots = spotIds(a);
		if (!spots.isEmpty())
		{
			m.put("spot", spots);
		}
		if (a.isDead())
		{
			m.put("dead", true);
		}
	}

	private Map<String, Object> selfState()
	{
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("hp", client.getBoostedSkillLevel(Skill.HITPOINTS));
		m.put("prayer", client.getBoostedSkillLevel(Skill.PRAYER));
		m.put("spec", client.getVarpValue(VARP_SPECIAL_ATTACK));
		m.put("energy", client.getEnergy());
		m.put("run", client.getVarpValue(173));
		LocalPoint dest = client.getLocalDestinationLocation();
		if (dest != null)
		{
			m.put("dest", tpl(WorldPoint.fromLocal(client, dest)));
		}
		List<String> prayers = new ArrayList<>();
		for (Prayer prayer : Prayer.values())
		{
			if (client.isPrayerActive(prayer))
			{
				prayers.add(prayer.name());
			}
		}
		if (!prayers.isEmpty())
		{
			m.put("prayers", prayers);
		}
		Map<String, Integer> boosted = new LinkedHashMap<>();
		for (Skill skill : COMBAT_SKILLS)
		{
			boosted.put(skill.getName().toLowerCase(), client.getBoostedSkillLevel(skill));
		}
		m.put("boosted", boosted);
		m.put("cam", new int[]{client.getCameraYaw(), client.getCameraPitch(), client.getScale()});
		return m;
	}

	private static List<int[]> items(ItemContainer container)
	{
		List<int[]> items = new ArrayList<>();
		if (container != null)
		{
			for (Item item : container.getItems())
			{
				items.add(new int[]{item.getId(), item.getQuantity()});
			}
		}
		return items;
	}

	// ---------------------------------------------------------------- scene

	private void writeScene(WorldView wv)
	{
		Map<String, Object> m = sceneMap(wv);
		lastCollision = copyCollision(wv);
		writer.write(gson.toJson(m));
	}

	private Map<String, Object> sceneMap(WorldView wv)
	{
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("type", "scene");
		m.put("t", client.getTickCount());
		m.put("ms", System.currentTimeMillis());
		m.put("instance", wv.isInstance());
		m.put("base", new int[]{wv.getBaseX(), wv.getBaseY()});
		m.put("plane", wv.getPlane());
		m.put("size", new int[]{wv.getSizeX(), wv.getSizeY()});
		m.put("regions", wv.getMapRegions());
		m.put("templateRegions", templateRegions(wv));
		m.put("room", client.getLocalPlayer() == null ? null : ROOMS.get(currentTemplateRegion()));
		if (wv.isInstance())
		{
			m.put("chunks", wv.getInstanceTemplateChunks());
		}
		m.put("collision", copyCollision(wv));
		m.put("objects", sceneObjects(wv));
		return m;
	}

	private Set<Integer> templateRegions(WorldView wv)
	{
		Set<Integer> regions = new HashSet<>();
		if (!wv.isInstance())
		{
			for (int r : wv.getMapRegions())
			{
				regions.add(r);
			}
			return regions;
		}
		for (int[][] plane : wv.getInstanceTemplateChunks())
		{
			for (int[] column : plane)
			{
				for (int chunk : column)
				{
					if (chunk == -1)
					{
						continue;
					}
					int x = (chunk >> 14 & 0x3FF) * 8;
					int y = (chunk >> 3 & 0x7FF) * 8;
					regions.add(((x >> 6) << 8) | (y >> 6));
				}
			}
		}
		return regions;
	}

	private List<Map<String, Object>> sceneObjects(WorldView wv)
	{
		List<Map<String, Object>> out = new ArrayList<>();
		for (Tile[][] plane : wv.getScene().getTiles())
		{
			for (Tile[] row : plane)
			{
				for (Tile tile : row)
				{
					if (tile == null)
					{
						continue;
					}
					GameObject[] gameObjects = tile.getGameObjects();
					if (gameObjects != null)
					{
						for (GameObject go : gameObjects)
						{
							// multi-tile objects are listed on every tile they cover; keep their SW tile only
							if (go != null && !(go.getRenderable() instanceof Actor)
								&& go.getSceneMinLocation().equals(tile.getSceneLocation()))
							{
								out.add(objectInfo(go));
							}
						}
					}
					if (tile.getWallObject() != null)
					{
						out.add(objectInfo(tile.getWallObject()));
					}
					if (tile.getGroundObject() != null)
					{
						out.add(objectInfo(tile.getGroundObject()));
					}
					if (tile.getDecorativeObject() != null)
					{
						out.add(objectInfo(tile.getDecorativeObject()));
					}
				}
			}
		}
		return out;
	}

	private Map<String, Object> objectInfo(TileObject o)
	{
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("id", o.getId());
		WorldPoint wp = o.getWorldLocation();
		if (o instanceof GameObject)
		{
			GameObject go = (GameObject) o;
			WorldView wv = client.getTopLevelWorldView();
			Point min = go.getSceneMinLocation();
			wp = new WorldPoint(wv.getBaseX() + min.getX(), wv.getBaseY() + min.getY(), o.getPlane());
			m.put("kind", "game");
			m.put("sz", new int[]{go.sizeX(), go.sizeY()});
			m.put("ori", go.getOrientation());
			m.put("cfg", go.getConfig());
			if (go.getRenderable() instanceof DynamicObject)
			{
				DynamicObject dyn = (DynamicObject) go.getRenderable();
				if (dyn.getAnimation() != null)
				{
					m.put("anim", dyn.getAnimation().getId());
				}
			}
		}
		else if (o instanceof WallObject)
		{
			WallObject wall = (WallObject) o;
			m.put("kind", "wall");
			m.put("ori", new int[]{wall.getOrientationA(), wall.getOrientationB()});
			m.put("cfg", wall.getConfig());
		}
		else if (o instanceof GroundObject)
		{
			m.put("kind", "ground");
		}
		else if (o instanceof DecorativeObject)
		{
			m.put("kind", "deco");
		}
		putPos(m, wp);
		return m;
	}

	private int[][][] copyCollision(WorldView wv)
	{
		CollisionData[] maps = wv.getCollisionMaps();
		if (maps == null)
		{
			return null;
		}
		int[][][] copy = new int[maps.length][][];
		for (int p = 0; p < maps.length; p++)
		{
			if (maps[p] == null)
			{
				continue;
			}
			int[][] flags = maps[p].getFlags();
			copy[p] = new int[flags.length][];
			for (int x = 0; x < flags.length; x++)
			{
				copy[p][x] = flags[x].clone();
			}
		}
		return copy;
	}

	private void diffCollision(WorldView wv)
	{
		CollisionData[] maps = wv.getCollisionMaps();
		if (maps == null || lastCollision == null)
		{
			return;
		}
		List<Object> changes = new ArrayList<>();
		for (int p = 0; p < maps.length && p < lastCollision.length; p++)
		{
			if (maps[p] == null || lastCollision[p] == null)
			{
				continue;
			}
			int[][] flags = maps[p].getFlags();
			for (int x = 0; x < flags.length; x++)
			{
				for (int y = 0; y < flags[x].length; y++)
				{
					if (flags[x][y] != lastCollision[p][x][y])
					{
						lastCollision[p][x][y] = flags[x][y];
						WorldPoint wp = new WorldPoint(wv.getBaseX() + x, wv.getBaseY() + y, p);
						Map<String, Object> c = new LinkedHashMap<>();
						putPos(c, wp);
						c.put("flags", flags[x][y]);
						changes.add(c);
					}
				}
			}
		}
		if (!changes.isEmpty())
		{
			ev("collision").put("cells", changes);
		}
	}

	// ---------------------------------------------------------------- events

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		GameState state = event.getGameState();
		if (state == GameState.LOGGED_IN && lastGameState == GameState.LOADING)
		{
			sceneDirty = true;
		}
		if (state == GameState.LOGIN_SCREEN || state == GameState.HOPPING)
		{
			stopRecording("logout");
		}
		lastGameState = state;
		ev("gamestate").put("state", state.name());
	}

	@Subscribe
	public void onNpcSpawned(NpcSpawned event)
	{
		NPC npc = event.getNpc();
		Map<String, Object> e = ev("npc_spawn");
		e.put("i", npc.getIndex());
		e.put("id", npc.getId());
		putPos(e, npc.getWorldLocation());
	}

	@Subscribe
	public void onNpcDespawned(NpcDespawned event)
	{
		NPC npc = event.getNpc();
		knownNpcs.remove(npc.getIndex());
		Map<String, Object> e = ev("npc_despawn");
		e.put("i", npc.getIndex());
		e.put("id", npc.getId());
		putPos(e, npc.getWorldLocation());
		e.put("dead", npc.isDead());
	}

	@Subscribe
	public void onNpcChanged(NpcChanged event)
	{
		Map<String, Object> e = ev("npc_change");
		e.put("i", event.getNpc().getIndex());
		e.put("from", event.getOld() == null ? -1 : event.getOld().getId());
		e.put("to", event.getNpc().getId());
	}

	@Subscribe
	public void onPlayerSpawned(PlayerSpawned event)
	{
		Map<String, Object> e = ev("player_spawn");
		e.put("name", event.getPlayer().getName());
		putPos(e, event.getPlayer().getWorldLocation());
	}

	@Subscribe
	public void onPlayerDespawned(PlayerDespawned event)
	{
		Map<String, Object> e = ev("player_despawn");
		e.put("name", event.getPlayer().getName());
		putPos(e, event.getPlayer().getWorldLocation());
	}

	@Subscribe
	public void onAnimationChanged(AnimationChanged event)
	{
		Actor a = event.getActor();
		Integer prev = lastAnim.put(a, a.getAnimation());
		if (prev != null && prev == a.getAnimation())
		{
			return;
		}
		Map<String, Object> e = ev("anim");
		e.put("actor", ref(a));
		e.put("anim", a.getAnimation());
	}

	@Subscribe
	public void onGraphicChanged(GraphicChanged event)
	{
		Actor a = event.getActor();
		Map<String, Object> e = ev("spotanim");
		e.put("actor", ref(a));
		List<int[]> spots = new ArrayList<>();
		if (a.getSpotAnims() != null)
		{
			for (ActorSpotAnim s : a.getSpotAnims())
			{
				spots.add(new int[]{s.getId(), s.getHeight(), s.getStartCycle()});
			}
		}
		e.put("spots", spots);
	}

	@Subscribe
	public void onGraphicsObjectCreated(GraphicsObjectCreated event)
	{
		GraphicsObject g = event.getGraphicsObject();
		LocalPoint lp = g.getLocation();
		Map<String, Object> e = ev("gfx");
		e.put("id", g.getId());
		putPos(e, WorldPoint.fromLocal(g.getWorldView(), lp.getX(), lp.getY(), g.getLevel()));
		e.put("start", g.getStartCycle());
		e.put("z", g.getZ());
	}

	@Subscribe
	public void onProjectileMoved(ProjectileMoved event)
	{
		recordProjectile(event.getProjectile());
	}

	private void recordProjectile(Projectile p)
	{
		if (!seenProjectiles.add(p))
		{
			return;
		}
		Map<String, Object> e = ev("projectile");
		e.put("id", p.getId());
		WorldPoint from = p.getSourcePoint();
		WorldPoint to = p.getTargetPoint();
		e.put("src", ref(p.getSourceActor()));
		if (p.getSourceActor() == null)
		{
			// player-fired projectiles come without a source actor; name whoever stands on the source tile
			e.put("srcOn", ref(actorOn(from)));
		}
		e.put("tgt", ref(p.getTargetActor()));
		e.put("from", tpl(from));
		e.put("wfrom", xyz(from));
		e.put("to", tpl(to));
		e.put("wto", xyz(to));
		e.put("start", p.getStartCycle());
		e.put("end", p.getEndCycle());
		e.put("h", new int[]{p.getStartHeight(), p.getEndHeight()});
		e.put("slope", p.getSlope());
		e.put("startPos", p.getStartPos());
	}

	@Subscribe
	public void onHitsplatApplied(HitsplatApplied event)
	{
		Hitsplat h = event.getHitsplat();
		Map<String, Object> e = ev("hitsplat");
		e.put("actor", ref(event.getActor()));
		e.put("amt", h.getAmount());
		e.put("type", h.getHitsplatType());
		e.put("gone", h.getDisappearsOnGameCycle());
		if (h.isOthers())
		{
			e.put("others", true);
		}
		if (h.isMine())
		{
			e.put("mine", true);
		}
	}

	@Subscribe
	public void onActorDeath(ActorDeath event)
	{
		ev("death").put("actor", ref(event.getActor()));
	}

	@Subscribe
	public void onInteractingChanged(InteractingChanged event)
	{
		Map<String, Object> e = ev("interact");
		e.put("src", ref(event.getSource()));
		e.put("tgt", ref(event.getTarget()));
	}

	@Subscribe
	public void onOverheadTextChanged(OverheadTextChanged event)
	{
		Map<String, Object> e = ev("overhead_text");
		e.put("actor", ref(event.getActor()));
		e.put("text", event.getOverheadText());
	}

	@Subscribe
	public void onSoundEffectPlayed(SoundEffectPlayed event)
	{
		Map<String, Object> e = ev("sound");
		e.put("id", event.getSoundId());
		e.put("src", ref(event.getSource()));
		e.put("delay", event.getDelay());
	}

	@Subscribe
	public void onAreaSoundEffectPlayed(AreaSoundEffectPlayed event)
	{
		WorldView wv = client.getTopLevelWorldView();
		Map<String, Object> e = ev("area_sound");
		e.put("id", event.getSoundId());
		e.put("src", ref(event.getSource()));
		putPos(e, new WorldPoint(wv.getBaseX() + event.getSceneX(), wv.getBaseY() + event.getSceneY(), wv.getPlane()));
		e.put("range", event.getRange());
		e.put("delay", event.getDelay());
	}

	@Subscribe
	public void onVarbitChanged(VarbitChanged event)
	{
		if (event.getVarbitId() != -1)
		{
			Map<String, Object> e = ev("varbit");
			e.put("id", event.getVarbitId());
			e.put("v", event.getValue());
		}
		else
		{
			Map<String, Object> e = ev("varp");
			e.put("id", event.getVarpId());
			e.put("v", event.getValue());
		}
	}

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		String type = event.getType().name();
		// skip private, friends-chat and clan conversations
		if (type.contains("PRIVATE") || type.contains("FRIENDSCHAT") || type.contains("CLAN_CHAT")
			|| type.contains("CLAN_GUEST_CHAT") || type.contains("CLAN_GIM_CHAT"))
		{
			return;
		}
		Map<String, Object> e = ev("chat");
		e.put("type", type);
		e.put("name", event.getName());
		e.put("msg", event.getMessage());
	}

	@Subscribe
	public void onStatChanged(StatChanged event)
	{
		Map<String, Object> e = ev("stat");
		e.put("skill", event.getSkill().getName());
		e.put("xp", event.getXp());
		e.put("lvl", event.getLevel());
		e.put("boosted", event.getBoostedLevel());
	}

	@Subscribe
	public void onItemContainerChanged(ItemContainerChanged event)
	{
		int id = event.getContainerId();
		if (id != INVENTORY_CONTAINER && id != EQUIPMENT_CONTAINER)
		{
			return;
		}
		ItemContainer container = event.getItemContainer();
		List<int[]> items = new ArrayList<>();
		for (Item item : container.getItems())
		{
			items.add(new int[]{item.getId(), item.getQuantity()});
		}
		Map<String, Object> e = ev(id == INVENTORY_CONTAINER ? "inventory" : "equipment");
		e.put("items", items);
	}

	@Subscribe
	public void onMenuOptionClicked(MenuOptionClicked event)
	{
		Map<String, Object> e = ev("click");
		e.put("ms", System.currentTimeMillis());
		e.put("option", event.getMenuOption());
		e.put("target", event.getMenuTarget());
		e.put("action", event.getMenuAction().name());
		e.put("id", event.getId());
		e.put("p0", event.getParam0());
		e.put("p1", event.getParam1());
		if (event.getItemId() > 0)
		{
			e.put("item", event.getItemId());
		}
	}

	@Subscribe
	public void onWidgetLoaded(WidgetLoaded event)
	{
		ev("widget_open").put("group", event.getGroupId());
	}

	@Subscribe
	public void onWidgetClosed(WidgetClosed event)
	{
		ev("widget_close").put("group", event.getGroupId());
	}

	// object spawns also fire for every object while a scene loads; those are covered by the scene line

	@Subscribe
	public void onItemSpawned(net.runelite.api.events.ItemSpawned event)
	{
		Map<String, Object> e = ev("item_spawn");
		e.put("id", event.getItem().getId());
		e.put("qty", event.getItem().getQuantity());
		e.put("pos", tpl(event.getTile().getWorldLocation()));
	}

	@Subscribe
	public void onItemDespawned(net.runelite.api.events.ItemDespawned event)
	{
		Map<String, Object> e = ev("item_despawn");
		e.put("id", event.getItem().getId());
		e.put("pos", tpl(event.getTile().getWorldLocation()));
	}

	@Subscribe
	public void onGameObjectSpawned(GameObjectSpawned event)
	{
		objectEvent("obj_spawn", event.getGameObject());
	}

	@Subscribe
	public void onGameObjectDespawned(GameObjectDespawned event)
	{
		objectEvent("obj_despawn", event.getGameObject());
	}

	@Subscribe
	public void onWallObjectSpawned(WallObjectSpawned event)
	{
		objectEvent("obj_spawn", event.getWallObject());
	}

	@Subscribe
	public void onWallObjectDespawned(WallObjectDespawned event)
	{
		objectEvent("obj_despawn", event.getWallObject());
	}

	@Subscribe
	public void onGroundObjectSpawned(GroundObjectSpawned event)
	{
		objectEvent("obj_spawn", event.getGroundObject());
	}

	@Subscribe
	public void onGroundObjectDespawned(GroundObjectDespawned event)
	{
		objectEvent("obj_despawn", event.getGroundObject());
	}

	@Subscribe
	public void onDecorativeObjectSpawned(DecorativeObjectSpawned event)
	{
		objectEvent("obj_spawn", event.getDecorativeObject());
	}

	@Subscribe
	public void onDecorativeObjectDespawned(DecorativeObjectDespawned event)
	{
		objectEvent("obj_despawn", event.getDecorativeObject());
	}

	private void objectEvent(String type, TileObject o)
	{
		if (writer == null || client.getGameState() != GameState.LOGGED_IN)
		{
			return;
		}
		ev(type).putAll(objectInfo(o));
	}

	// ---------------------------------------------------------------- helpers

	private static final int TOB_PARTY_NAMES = 330;
	private static final int TOB_STATE_VARBIT = 6440;
	private List<String> lastParty = new ArrayList<>();

	/** The ToB party (names from the party HUD); when the local player isn't in it, they're spectating. */
	private void recordParty(Map<String, Object> tick)
	{
		List<String> party = new ArrayList<>();
		for (int i = 0; i < 5; i++)
		{
			String name = client.getVarcStrValue(TOB_PARTY_NAMES + i);
			if (name != null && !name.isEmpty())
			{
				party.add(Text.sanitize(name));
			}
		}
		if (!party.equals(lastParty))
		{
			lastParty = party;
			Map<String, Object> e = new LinkedHashMap<>();
			e.put("type", "party");
			e.put("t", client.getTickCount());
			e.put("names", party);
			e.put("tobState", client.getVarbitValue(TOB_STATE_VARBIT));
			writer.write(gson.toJson(e));
		}
		String me = client.getLocalPlayer().getName();
		if (!party.isEmpty() && me != null && !party.contains(Text.sanitize(me)))
		{
			tick.put("spec", true);
		}
	}

	private Map<String, Object> ev(String type)
	{
		Map<String, Object> e = new LinkedHashMap<>();
		e.put("e", type);
		e.put("cyc", client.getGameCycle());
		e.put("n", events.size());
		events.add(e);
		return e;
	}

	private static Object ref(Actor a)
	{
		if (a instanceof NPC)
		{
			NPC npc = (NPC) a;
			return Map.of("n", npc.getIndex(), "id", npc.getId());
		}
		if (a instanceof Player)
		{
			return Map.of("p", String.valueOf(a.getName()));
		}
		return null;
	}

	private Actor actorOn(WorldPoint wp)
	{
		if (wp == null)
		{
			return null;
		}
		WorldView wv = client.getTopLevelWorldView();
		for (Player player : wv.players())
		{
			if (wp.equals(player.getWorldLocation()))
			{
				return player;
			}
		}
		for (NPC npc : wv.npcs())
		{
			if (wp.equals(npc.getWorldLocation()))
			{
				return npc;
			}
		}
		return null;
	}

	private static List<Integer> spotIds(Actor a)
	{
		List<Integer> ids = new ArrayList<>();
		if (a.getSpotAnims() != null)
		{
			for (ActorSpotAnim s : a.getSpotAnims())
			{
				ids.add(s.getId());
			}
		}
		return ids;
	}

	/** Writes "pos" (template coordinates, stable across instances) and "wpos" (raw world coordinates). */
	private void putPos(Map<String, Object> m, WorldPoint wp)
	{
		m.put("pos", tpl(wp));
		m.put("wpos", xyz(wp));
	}

	/** Converts an instance world point to its template (non-instanced) coordinates. */
	private int[] tpl(WorldPoint wp)
	{
		if (wp == null)
		{
			return null;
		}
		WorldView wv = client.getTopLevelWorldView();
		if (wv.isInstance())
		{
			// the x/y overload, because fromWorld(wv, WorldPoint) rejects points on other planes
			LocalPoint lp = LocalPoint.fromWorld(wv, wp.getX(), wp.getY());
			if (lp == null)
			{
				return null;
			}
			wp = WorldPoint.fromLocalInstance(client, lp, wp.getPlane());
		}
		return xyz(wp);
	}

	private static int[] xyz(WorldPoint wp)
	{
		return wp == null ? null : new int[]{wp.getX(), wp.getY(), wp.getPlane()};
	}
}
