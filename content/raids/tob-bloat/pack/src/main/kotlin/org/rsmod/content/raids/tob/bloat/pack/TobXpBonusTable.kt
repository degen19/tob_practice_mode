package org.rsmod.content.raids.tob.bloat.pack

import dev.openrune.definition.dbtables.DBTable
import dev.openrune.definition.dbtables.dbTable
import dev.openrune.definition.util.VarType

/**
 * The Theatre bosses' combat xp bonus by party size, in thousandths (1700 = +70%): up to three, four, five. What the
 * main game gives (the Customizable XP drops plugin's table, which its predicted hit is checked against), so client
 * plugins that work a hit out from your xp read it right here too.
 */
object TobXpBonusTable {
    const val NPC = 0
    const val UP_TO_THREE = 1
    const val FOUR = 2
    const val FIVE = 3

    fun bonuses(): DBTable =
        dbTable("dbtable.tob_xp_bonus", serverOnly = true) {
            column("npc", NPC, VarType.NPC)
            column("up_to_three", UP_TO_THREE, VarType.INT)
            column("four", FOUR, VarType.INT)
            column("five", FIVE, VarType.INT)

            fun bonus(row: String, npc: String, upToThree: Int, four: Int, five: Int) {
                row(row) {
                    columnRSCM(NPC, npc)
                    column(UP_TO_THREE, upToThree)
                    column(FOUR, four)
                    column(FIVE, five)
                }
            }

            bonus("dbrow.tob_xp_bonus_bloat_story", "npc.tob_bloat_story", 1075, 1075, 1075)
            bonus("dbrow.tob_xp_bonus_nylo_melee_story", "npc.nylocas_boss_melee_story", 1025, 1025, 1025)
            bonus("dbrow.tob_xp_bonus_nylo_magic_story", "npc.nylocas_boss_magic_story", 1025, 1025, 1025)
            bonus("dbrow.tob_xp_bonus_nylo_ranged_story", "npc.nylocas_boss_ranged_story", 1025, 1025, 1025)
            bonus("dbrow.tob_xp_bonus_sotetseg_story", "npc.tob_sotetseg_combat_story", 1045, 1045, 1045)
            bonus("dbrow.tob_xp_bonus_verzik_p1_story", "npc.verzik_phase1_story", 1050, 1050, 1050)
            bonus("dbrow.tob_xp_bonus_verzik_p1_to2_story", "npc.verzik_phase1_to2_transition_story", 1050, 1050, 1050)
            bonus("dbrow.tob_xp_bonus_verzik_p2_story", "npc.verzik_phase2_story", 1025, 1025, 1025)
            bonus("dbrow.tob_xp_bonus_verzik_p2_to3_story", "npc.verzik_phase2_to3_transition_story", 1025, 1025, 1025)
            bonus("dbrow.tob_xp_bonus_verzik_p3_story", "npc.verzik_phase3_story", 1125, 1125, 1125)
            bonus("dbrow.tob_xp_bonus_verzik_bat_story", "npc.verzik_death_bat_story", 1125, 1125, 1125)

            bonus("dbrow.tob_xp_bonus_bloat", "npc.tob_bloat", 1700, 1775, 1850)
            bonus("dbrow.tob_xp_bonus_nylo_melee", "npc.nylocas_boss_melee", 1175, 1200, 1200)
            bonus("dbrow.tob_xp_bonus_nylo_magic", "npc.nylocas_boss_magic", 1175, 1200, 1200)
            bonus("dbrow.tob_xp_bonus_nylo_ranged", "npc.nylocas_boss_ranged", 1175, 1200, 1200)
            bonus("dbrow.tob_xp_bonus_sotetseg", "npc.tob_sotetseg_combat", 1375, 1375, 1375)
            bonus("dbrow.tob_xp_bonus_verzik_p1", "npc.verzik_phase1", 1050, 1050, 1050)
            bonus("dbrow.tob_xp_bonus_verzik_p1_to2", "npc.verzik_phase1_to2_transition", 1050, 1050, 1050)
            bonus("dbrow.tob_xp_bonus_verzik_p2", "npc.verzik_phase2", 1300, 1300, 1300)
            bonus("dbrow.tob_xp_bonus_verzik_p2_to3", "npc.verzik_phase2_to3_transition", 1300, 1300, 1300)
            bonus("dbrow.tob_xp_bonus_verzik_p3", "npc.verzik_phase3", 1575, 1575, 1575)
            bonus("dbrow.tob_xp_bonus_verzik_bat", "npc.verzik_death_bat", 1575, 1575, 1575)

            bonus("dbrow.tob_xp_bonus_bloat_hard", "npc.tob_bloat_hard", 1800, 1850, 1850)
            bonus("dbrow.tob_xp_bonus_nylo_melee_hard", "npc.nylocas_boss_melee_hard", 1175, 1200, 1200)
            bonus("dbrow.tob_xp_bonus_nylo_magic_hard", "npc.nylocas_boss_magic_hard", 1175, 1200, 1200)
            bonus("dbrow.tob_xp_bonus_nylo_ranged_hard", "npc.nylocas_boss_ranged_hard", 1175, 1200, 1200)
            bonus("dbrow.tob_xp_bonus_sotetseg_hard", "npc.tob_sotetseg_combat_hard", 1400, 1400, 1400)
            bonus("dbrow.tob_xp_bonus_verzik_p1_hard", "npc.verzik_phase1_hard", 1050, 1050, 1050)
            bonus("dbrow.tob_xp_bonus_verzik_p1_to2_hard", "npc.verzik_phase1_to2_transition_hard", 1050, 1050, 1050)
            bonus("dbrow.tob_xp_bonus_verzik_p2_hard", "npc.verzik_phase2_hard", 1300, 1300, 1300)
            bonus("dbrow.tob_xp_bonus_verzik_p2_to3_hard", "npc.verzik_phase2_to3_transition_hard", 1300, 1300, 1300)
            bonus("dbrow.tob_xp_bonus_verzik_p3_hard", "npc.verzik_phase3_hard", 1575, 1575, 1575)
            bonus("dbrow.tob_xp_bonus_verzik_bat_hard", "npc.verzik_death_bat_hard", 1575, 1575, 1575)
        }
}
