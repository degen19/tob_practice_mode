package org.rsmod.api.obj.plugin

import dev.openrune.ServerCacheManager
import dev.openrune.types.ItemServerType
import jakarta.inject.Inject
import org.rsmod.api.config.Constants
import org.rsmod.api.invtx.invAdd
import dev.openrune.util.Wearpos
import org.rsmod.api.player.hook.ObjTakeRoute
import org.rsmod.api.player.hook.ObjTakeRoutes
import org.rsmod.api.player.hook.PlayerObjTakeValidator
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.repo.obj.ObjRepository
import org.rsmod.api.script.advanced.onDefaultOpObj3
import org.rsmod.game.entity.Player
import org.rsmod.game.inv.InvObj
import org.rsmod.game.obj.Obj
import org.rsmod.objtx.TransactionResultList
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

public class ObjTakePlugin
@Inject
constructor(
    private val repo: ObjRepository,
    private val takeValidator: PlayerObjTakeValidator,
) : PluginScript() {
    override fun ScriptContext.startup() {
        onDefaultOpObj3 { triggerTake(it.obj) }
        ObjTakeRoutes.add(QuiverRoute)
    }

    private suspend fun ProtectedAccess.triggerTake(obj: Obj) {
        val type = ServerCacheManager.getItem(obj.type) ?: return
        val denial = takeValidator.validate(player, obj, type)
        if (denial != null) {
            if (denial.isNotEmpty()) mes(denial)
            return
        }
        if (ObjTakeRoutes.find(player, obj, type) == null && !player.hasInvSpace(obj)) {
            player.mes(Constants.dm_take_invspace)
            return
        }
        player.resetAnim()
        if (player.coords != obj.coords) {
            takeFar(obj, type)
        } else {
            soundSynth("synth.pick2")
            player.takeClose(obj, type)
        }
    }

    private suspend fun ProtectedAccess.takeFar(obj: Obj, type: ItemServerType) {
        delay(1)
        anim("seq.human_pickuptable")
        soundSynth("synth.pick2")
        player.takeClose(obj, type)
    }

    private fun Player.takeClose(obj: Obj, type: ItemServerType) {
        val route = ObjTakeRoutes.find(this, obj, type)
        if (route != null) {
            if (!repo.del(obj)) {
                mes(Constants.dm_take_taken)
                return
            }
            route.commit(this, obj, type)
            return
        }
        val take = transaction(obj)
        if (take.failure) {
            mes(Constants.dm_take_invspace)
            return
        }
        if (!repo.del(obj)) {
            mes(Constants.dm_take_taken)
            return
        }
        take.commitAll()
    }

    private fun Player.hasInvSpace(obj: Obj): Boolean = transaction(obj).success

    private fun Player.transaction(obj: Obj): TransactionResultList<InvObj> =
        invAdd(inv, obj.type, obj.count, autoCommit = false)
}

/** Ammo-picking behaviour: ammo matching what's in the quiver slot goes onto it (the setting is on by default). */
private object QuiverRoute : ObjTakeRoute {
    override fun accepts(player: Player, obj: Obj, objType: ItemServerType): Boolean {
        if (player.vars["varbit.take_ammo_toggle"] != 0) return false
        val worn = player.worn[Wearpos.Quiver.slot] ?: return false
        return worn.id == obj.type && worn.count.toLong() + obj.count <= Int.MAX_VALUE
    }

    override fun commit(player: Player, obj: Obj, objType: ItemServerType) {
        val worn = player.worn[Wearpos.Quiver.slot] ?: return
        player.worn[Wearpos.Quiver.slot] = worn.copy(count = worn.count + obj.count)
    }
}
