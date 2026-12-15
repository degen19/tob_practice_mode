package org.rsmod.content.other.consumables

import dev.openrune.ServerCacheManager
import dev.openrune.rscm.RSCM.asRSCM
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode
import org.junit.jupiter.api.parallel.ResourceLock
import org.rsmod.annotations.InternalApi
import org.rsmod.api.area.checker.AreaChecker
import org.rsmod.api.inv.storage.PlayerItemStorage
import org.rsmod.api.invtx.InvTransactionsScript
import org.rsmod.api.mechanics.toxins.impl.PlayerDisease
import org.rsmod.api.mechanics.toxins.impl.PlayerPoison
import org.rsmod.api.mechanics.toxins.impl.PlayerVenom
import org.rsmod.api.player.hit.processor.DamageOnlyPlayerHitProcessor
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.protect.ProtectedAccessContextFactory
import org.rsmod.api.player.protect.ProtectedAccessLauncher
import org.rsmod.api.player.vars.VarPlayerIntMapSetter
import org.rsmod.api.registry.controller.ControllerRegistry
import org.rsmod.api.registry.loc.LocRegistryNormal
import org.rsmod.api.registry.npc.NpcRegistry
import org.rsmod.api.registry.region.RegionRegistry
import org.rsmod.api.registry.zone.ZonePlayerActivityBitSet
import org.rsmod.api.registry.zone.ZoneUpdateMap
import org.rsmod.content.other.consumables.food.ConsumeFoodScript
import org.rsmod.content.other.consumables.food.FoodEffectService
import org.rsmod.content.other.consumables.food.FoodSpecialEffectService
import org.rsmod.content.other.consumables.food.kebab.KebabEffect
import org.rsmod.content.other.consumables.food.stew.SpicyStewEffect
import org.rsmod.content.other.consumables.heart.HeartEffectService
import org.rsmod.content.other.consumables.potion.ConsumePotionScript
import org.rsmod.content.other.consumables.potion.PotionEffectService
import org.rsmod.content.other.consumables.potion.PotionSpecialEffectService
import org.rsmod.content.other.consumables.potion.RelicymEffect
import org.rsmod.content.other.consumables.potion.cox.CoxOverloadEffect
import org.rsmod.content.other.consumables.potion.cox.CoxPotionEffect
import org.rsmod.content.other.consumables.potion.cox.CoxPrayerEnhanceEffect
import org.rsmod.content.other.consumables.potion.moons.MoonlightPotionEffect
import org.rsmod.content.other.consumables.potion.nmz.NightmareZoneAbsorptionEffect
import org.rsmod.content.other.consumables.potion.nmz.NightmareZoneOverloadEffect
import org.rsmod.content.other.consumables.potion.nmz.NightmareZonePotionEffect
import org.rsmod.content.other.consumables.potion.overload.OverloadEffectService
import org.rsmod.content.other.consumables.potion.toa.ToaLiquidAdrenalineEffect
import org.rsmod.content.other.consumables.potion.toa.ToaOverTimeEffect
import org.rsmod.content.other.consumables.potion.toa.ToaPotionEffect
import org.rsmod.content.other.consumables.potion.toa.ToaSmellingSaltsEffect
import dev.openrune.util.Wearpos
import org.rsmod.api.player.stat.stat
import org.rsmod.events.EventBus
import org.rsmod.game.MapClock
import org.rsmod.game.area.AreaIndex
import org.rsmod.game.cheat.CheatCommandMap
import org.rsmod.game.client.Client
import org.rsmod.game.entity.ControllerList
import org.rsmod.game.entity.NpcList
import org.rsmod.game.entity.Player
import org.rsmod.game.entity.PlayerList
import org.rsmod.game.inv.InvObj
import org.rsmod.game.inv.InvVirtualStorageHolder
import org.rsmod.game.inv.Inventory
import org.rsmod.game.map.LocZoneStorage
import org.rsmod.game.queue.EngineQueueCache
import org.rsmod.game.region.RegionListLarge
import org.rsmod.game.region.RegionListSmall
import org.rsmod.game.region.RegionListWorldEntity
import org.rsmod.plugin.scripts.ScriptContext
import org.rsmod.routefinder.collision.CollisionFlagMap

@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock("ServerCacheManager")
class HealthOrbCureTest {
    @Test
    fun `clicking health orb when healthy does nothing and touches no items`() {
        val script = createScript()
        val p = player()
        p.inv[0] = InvObj(ANTIPOISON_4)
        val before = snapshot(p)

        assertFalse(run(p) { with(script) { cureFromHealthOrb() } })
        assertEquals(before, snapshot(p))
    }

    @Test
    fun `clicking health orb while poisoned drinks the strongest cure and clears poison`() {
        val script = createScript()
        val p = player()
        p.inv[0] = InvObj(SHARK)
        p.inv[2] = InvObj(ANTIPOISON_4)
        p.inv[5] = InvObj(SANFEW_4)
        VarPlayerIntMapSetter.set(p, "varp.poison_severity", 10)

        assertTrue(run(p) { with(script) { cureFromHealthOrb() } })
        assertFalse(PlayerPoison.isPoisoned(p))
        assertEquals(ANTIPOISON_4.asRSCM(), p.inv[2]?.id)
        assertEquals(SANFEW_3.asRSCM(), p.inv[5]?.id)
        assertEquals(1, p.inv.count(SHARK))
    }

    @Test
    fun `of one cure the orb drinks the potion with the fewest doses left`() {
        val script = createScript()
        val p = player()
        p.inv[0] = InvObj(ANTIPOISON_4)
        p.inv[4] = InvObj(ANTIPOISON_1)
        VarPlayerIntMapSetter.set(p, "varp.poison_severity", 10)

        assertTrue(run(p) { with(script) { cureFromHealthOrb() } })
        assertEquals(ANTIPOISON_4.asRSCM(), p.inv[0]?.id)
        assertEquals(VIAL.asRSCM(), p.inv[4]?.id)
    }

    @Test
    fun `potions come before the prayer book`() {
        val script = createScript()
        val p = player()
        p.inv[0] = InvObj(PRAYER_BOOK)
        p.inv[1] = InvObj(ANTIPOISON_4)
        p.worn[Wearpos.Front.slot] = InvObj(HOLY_SYMBOL)
        VarPlayerIntMapSetter.set(p, "varp.poison_severity", PlayerPoison.severityForInitialDamage(7))

        assertTrue(run(p) { with(script) { cureFromHealthOrb() } })
        assertEquals(ANTIPOISON_3.asRSCM(), p.inv[1]?.id)
        assertEquals(99, p.stat("stat.prayer"))
    }

    @Test
    fun `clicking health orb with full inventory and 1-dose cure replaces slot with empty vial`() {
        val script = createScript()
        val p = player()
        for (slot in p.inv.indices) p.inv[slot] = InvObj(SHARK)
        p.inv[27] = InvObj(ANTIPOISON_1)
        VarPlayerIntMapSetter.set(p, "varp.poison_severity", 6)

        assertTrue(run(p) { with(script) { cureFromHealthOrb() } })
        assertFalse(PlayerPoison.isPoisoned(p))
        assertEquals(VIAL.asRSCM(), p.inv[27]?.id)
        assertEquals(27, p.inv.count(SHARK))
        assertEquals(1, p.inv.count(VIAL))
        assertEquals(0, p.inv.count(ANTIPOISON_1))
    }

    @Test
    fun `clicking health orb while envenomed drinks anti-venom and clears venom`() {
        val script = createScript()
        val p = player()
        p.inv[1] = InvObj(ANTI_VENOM_4)
        VarPlayerIntMapSetter.set(p, "varp.venom_strikes", 2)

        assertTrue(run(p) { with(script) { cureFromHealthOrb() } })
        assertFalse(PlayerVenom.isEnvenomed(p))
        assertFalse(PlayerPoison.isPoisoned(p))
        assertEquals(ANTI_VENOM_3.asRSCM(), p.inv[1]?.id)
    }

    @Test
    fun `clicking health orb while envenomed with sanfew reduces venom to poison`() {
        val script = createScript()
        val p = player()
        p.inv[0] = InvObj(SANFEW_4)
        VarPlayerIntMapSetter.set(p, "varp.venom_strikes", 2)

        assertTrue(run(p) { with(script) { cureFromHealthOrb() } })
        assertFalse(PlayerVenom.isEnvenomed(p))
        assertTrue(PlayerPoison.isPoisoned(p))
        assertEquals(SANFEW_3.asRSCM(), p.inv[0]?.id)
    }

    @Test
    fun `clicking health orb while diseased drinks disease cure and ignores plain antipoison`() {
        val script = createScript()
        val p = player()
        p.inv[0] = InvObj(ANTIPOISON_4)
        p.inv[3] = InvObj(RELICYMS_4)
        VarPlayerIntMapSetter.set(p, "varp.disease_drain", 1)

        assertTrue(run(p) { with(script) { cureFromHealthOrb() } })
        assertFalse(PlayerDisease.isDiseased(p))
        assertEquals(ANTIPOISON_4.asRSCM(), p.inv[0]?.id)
        assertEquals(RELICYMS_3.asRSCM(), p.inv[3]?.id)
    }

    @Test
    fun `repeated same-tick click is blocked by potion delay without losing a second dose`() {
        val script = createScript()
        val p = player()
        p.inv[0] = InvObj(SANFEW_4)
        VarPlayerIntMapSetter.set(p, "varp.venom_strikes", 2)

        assertTrue(run(p) { with(script) { cureFromHealthOrb() } })
        assertEquals(SANFEW_3.asRSCM(), p.inv[0]?.id)
        val afterFirst = snapshot(p)

        // Still poisoned after venom -> poison reduction, but same-tick click must not double-drink.
        assertFalse(run(p) { with(script) { cureFromHealthOrb() } })
        assertEquals(afterFirst, snapshot(p))
    }

    @Test
    fun `with no potion the prayer book cures poison for its prayer points`() {
        val script = createScript()
        val p = player()
        p.inv[0] = InvObj(PRAYER_BOOK)
        p.worn[Wearpos.Front.slot] = InvObj(HOLY_SYMBOL)
        VarPlayerIntMapSetter.set(p, "varp.poison_severity", PlayerPoison.severityForInitialDamage(7))

        assertTrue(run(p) { with(script) { cureFromHealthOrb() } })
        assertFalse(PlayerPoison.isPoisoned(p))
        assertEquals(96, p.stat("stat.prayer"))
        assertEquals(1, p.inv.count(PRAYER_BOOK))
    }

    @Test
    fun `short of prayer points the prayer book only weakens the poison`() {
        val script = createScript()
        val p = player()
        p.inv[0] = InvObj(PRAYER_BOOK)
        p.worn[Wearpos.Front.slot] = InvObj(HALLOWED_SYMBOL)
        p.statMap.setCurrentLevel("stat.prayer", 1)
        VarPlayerIntMapSetter.set(p, "varp.poison_severity", PlayerPoison.severityForInitialDamage(7))

        assertTrue(run(p) { with(script) { cureFromHealthOrb() } })
        assertEquals(0, p.stat("stat.prayer"))
        assertEquals(5, PlayerPoison.damageForSeverity(p.vars["varp.poison_severity"]))
    }

    @Test
    fun `with no remedy at all the orb falls back on Cure Me, after the prayer book`() {
        var cast = 0
        val fallbacks = HealthOrbFallbacks().apply { add { cast++; true } }
        val script = createScript(fallbacks)
        val p = player()
        VarPlayerIntMapSetter.set(p, "varp.poison_severity", 10)
        assertTrue(run(p) { with(script) { cureFromHealthOrb() } })
        assertEquals(1, cast)

        p.inv[0] = InvObj(PRAYER_BOOK)
        p.worn[Wearpos.Front.slot] = InvObj(HOLY_SYMBOL)
        assertTrue(run(p) { with(script) { cureFromHealthOrb() } })
        assertEquals(1, cast)
    }

    @Test
    fun `the prayer book needs a symbol worn`() {
        val script = createScript()
        val p = player()
        p.inv[0] = InvObj(PRAYER_BOOK)
        VarPlayerIntMapSetter.set(p, "varp.poison_severity", 10)

        assertFalse(run(p) { with(script) { cureFromHealthOrb() } })
        assertTrue(PlayerPoison.isPoisoned(p))
        assertEquals(99, p.stat("stat.prayer"))
    }

    private fun createScript(fallbacks: HealthOrbFallbacks = HealthOrbFallbacks()): HealthOrbCureScript {
        val events = EventBus()
        val clock = MapClock().apply { cycle = 100 }
        val collision = CollisionFlagMap()
        val updates = ZoneUpdateMap()
        val zones = LocZoneStorage()
        val activity = ZonePlayerActivityBitSet()
        val npcs = NpcRegistry(NpcList(), collision, events)
        val normal = LocRegistryNormal(updates, collision, zones)
        val regions =
            RegionRegistry(
                RegionListSmall(),
                RegionListLarge(),
                RegionListWorldEntity(),
                normal,
                collision,
                zones,
                npcs,
                ControllerRegistry(clock, ControllerList()),
                activity,
            )
        val areaChecker = AreaChecker(regions, AreaIndex())
        val activityAccess = ConsumableActivityAccess(emptySet())
        val overloadEffects = OverloadEffectService()
        val potionSpecial =
            PotionSpecialEffectService(
                coxEffects = CoxPotionEffect(CoxPrayerEnhanceEffect(), CoxOverloadEffect(overloadEffects)),
                toaEffects =
                    ToaPotionEffect(
                        ToaSmellingSaltsEffect(),
                        ToaLiquidAdrenalineEffect(),
                        ToaOverTimeEffect(),
                        activityAccess,
                    ),
                nightmareZoneEffects = NightmareZonePotionEffect(NightmareZoneOverloadEffect(overloadEffects), NightmareZoneAbsorptionEffect()),
                moonlightEffects = MoonlightPotionEffect(),
                relicymEffects = RelicymEffect(),
                heartEffects = HeartEffectService(clock),
                worldClock = clock,
            )
        val hitProcessor = DamageOnlyPlayerHitProcessor(EventBus(), NpcList(), PlayerList())
        val potionEffects = PotionEffectService(potionSpecial, clock, hitProcessor)
        val consumePotion = ConsumePotionScript(areaChecker, potionEffects, activityAccess, PlayerList(), org.rsmod.api.player.protect.ProtectedAccessLauncher(io.mockk.mockk<ProtectedAccessContextFactory> { io.mockk.every { create() } returns ProtectedAccessContextFactory.empty() }))
        val foodSpecial = FoodSpecialEffectService(SpicyStewEffect(), KebabEffect())
        val consumeFood = ConsumeFoodScript(areaChecker, FoodEffectService(), foodSpecial, activityAccess)
        return HealthOrbCureScript(consumePotion, consumeFood, fallbacks)
    }

    private fun run(p: Player, block: ProtectedAccess.() -> Boolean): Boolean {
        var result = false
        check(
            ProtectedAccessLauncher.withProtectedAccess(p, ProtectedAccessContextFactory.empty()) {
                result = block()
            },
        ) { "player busy" }
        return result
    }

    private fun snapshot(p: Player) = p.inv.indices.map { p.inv[it]?.let { o -> o.id to o.count } }

    @OptIn(InternalApi::class)
    private fun player(): Player =
        Player().apply {
            client = SilentClient()
            uuid = 804L
            slotId = 1
            assignUid()
            currentMapClock = 100
            processedMapClock = 100
            inv = Inventory(checkNotNull(ServerCacheManager.getInventory("inv.inv".asRSCM())), arrayOfNulls(28))
            worn = Inventory(checkNotNull(ServerCacheManager.getInventory("inv.worn".asRSCM())), arrayOfNulls(14))
            for (stat in ServerCacheManager.getStats().values) {
                statMap.setBaseLevel(stat.internalName, 99)
                statMap.setCurrentLevel(stat.internalName, 99)
                statMap.setXP(stat.internalName, 13_034_431)
            }
        }

    private class SilentClient : Client<Any, Any> {
        override fun write(message: Any) {}

        override fun close() {}

        override fun read(player: Player) {}

        override fun flush() {}

        override fun flushHighPriority() {}

        override fun unregister(service: Any, player: Player) {}
    }

    companion object {
        private const val SHARK = "obj.shark"
        private const val VIAL = "obj.vial_empty"
        private const val ANTIPOISON_4 = "obj.4doseantipoison"
        private const val ANTIPOISON_3 = "obj.3doseantipoison"
        private const val ANTIPOISON_1 = "obj.1doseantipoison"
        private const val ANTI_VENOM_4 = "obj.antivenom4"
        private const val ANTI_VENOM_3 = "obj.antivenom3"
        private const val SANFEW_4 = "obj.sanfew_salve_4_dose"
        private const val SANFEW_3 = "obj.sanfew_salve_3_dose"
        private const val RELICYMS_4 = "obj.relicyms_balm4"
        private const val RELICYMS_3 = "obj.relicyms_balm3"
        private const val PRAYER_BOOK = "obj.brain_inv_saradomin_book"
        private const val HOLY_SYMBOL = "obj.blessedstar"
        private const val HALLOWED_SYMBOL = "obj.hallowed_symbol"

        private val restored = mutableListOf<() -> Unit>()

        @OptIn(InternalApi::class)
        @JvmStatic
        @BeforeAll
        fun cache() {
            val root =
                generateSequence(Path.of("").toAbsolutePath()) { it.parent }.first {
                    Files.isRegularFile(it.resolve("game.yml"))
                }
            val revision =
                Files.readAllLines(root.resolve("game.yml"))
                    .first { it.startsWith("revision:") }
                    .substringAfter(':')
                    .trim()
                    .substringBefore('.')
                    .toInt()
            ServerCacheManager.init(revision).close()
            for ((owner, name) in
                listOf(
                    "org.rsmod.api.invtx.InvTransactionsScriptKt" to "cachedInventoryTransactions",
                    "org.rsmod.api.invtx.VirtualInvTransactionsKt" to "cachedPlayerItemStorage",
                )) {
                val field = Class.forName(owner).getDeclaredField(name).apply { isAccessible = true }
                val old = field.get(null)
                restored += { field.set(null, old) }
            }
            val oldStorage = InvVirtualStorageHolder.instance
            restored += { InvVirtualStorageHolder.instance = oldStorage }
            with(InvTransactionsScript(PlayerItemStorage(emptySet()))) {
                ScriptContext(EventBus(), CheatCommandMap(), EngineQueueCache()).startup()
            }
        }

        @JvmStatic
        @AfterAll
        fun restore() {
            restored.asReversed().forEach { it() }
            restored.clear()
        }
    }
}
