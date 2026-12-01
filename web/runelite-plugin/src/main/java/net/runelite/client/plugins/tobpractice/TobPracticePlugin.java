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
import net.runelite.api.events.GameStateChanged;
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
import net.runelite.client.ui.overlay.OverlayManager;

/**
 * The ToB Practice server's own plugin, bundled by the launcher: the features that need data only this server sends
 * (web/runelite-plugin/SERVER_DATA.md). Nylo Death Indicators: when any raider throws an attack that will kill a
 * nylocas, it's marked dead (NPC.setDead, which Nyloer reads) and no longer drawn or clicked on this screen.
 * Predicted Hits: the damage each raider (or bot) throws on a tick shows over their head as their XP drop comes.
 */
@PluginDescriptor(
	name = "ToB Practice",
	description = "ToB Practice server features: Nylo Death Indicators and Predicted Hits for the whole raid",
	tags = {"tob", "theatre", "nylo", "nylocas", "death", "indicators", "predicted", "hit", "party"}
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

	private final PredictedHits predictedHits = new PredictedHits();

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
		clientThread.invoke(this::baseline);
	}

	@Override
	protected void shutDown()
	{
		renderCallbackManager.unregister(renderCallback);
		overlayManager.remove(predictedHitsOverlay);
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
		}
		else if (state == GameState.LOGGED_IN && dooms.isEmpty())
		{
			baseline();
		}
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (event.getGroup().equals(TobPracticeConfig.GROUP) && !config.nyloDeathIndicators())
		{
			clientThread.invoke(this::reviveAll);
		}
	}

	@Subscribe
	public void onVarbitChanged(VarbitChanged event)
	{
		int varp = event.getVarpId();
		if (event.getVarbitId() != -1)
		{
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
		dooms.forget(event.getNpc().getIndex());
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
