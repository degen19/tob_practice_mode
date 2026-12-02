package org.rsmod.content.raids.tob.solo

/** A room tick count as the in-game timer shows it (m:ss.d). */
fun raidTime(ticks: Int): String {
    val cs = ticks * 60
    return "%d:%02d.%d".format(cs / 6000, cs / 100 % 60, cs / 10 % 10)
}
