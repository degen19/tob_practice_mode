package org.rsmod.content.other.consumables.potion

import dev.openrune.ServerCacheManager
import dev.openrune.rscm.RSCM.asRSCM
import dev.openrune.rscm.RSCMType
import org.rsmod.api.script.onOpHeld1
import org.rsmod.api.script.onOpHeld2
import org.rsmod.api.script.onOpHeld3
import org.rsmod.api.script.onOpHeld4
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext

class VialOfWaterScript : PluginScript() {
    override fun ScriptContext.startup() {
        val water = ServerCacheManager.getItem(VIAL_WATER.asRSCM(RSCMType.OBJ)) ?: return
        val vial = ServerCacheManager.getItem(VIAL_EMPTY.asRSCM(RSCMType.OBJ)) ?: return
        when (water.interfaceOptions.indexOfFirst { it.equals(EMPTY, ignoreCase = true) } + 1) {
            1 -> onOpHeld1(water) { emptyPotion(it.inventory, it.slot, it.type, vial) }
            2 -> onOpHeld2(water) { emptyPotion(it.inventory, it.slot, it.type, vial) }
            3 -> onOpHeld3(water) { emptyPotion(it.inventory, it.slot, it.type, vial) }
            4 -> onOpHeld4(water) { emptyPotion(it.inventory, it.slot, it.type, vial) }
        }
    }

    private companion object {
        const val VIAL_WATER = "obj.vial_water"
        const val VIAL_EMPTY = "obj.vial_empty"
        const val EMPTY = "Empty"
    }
}
