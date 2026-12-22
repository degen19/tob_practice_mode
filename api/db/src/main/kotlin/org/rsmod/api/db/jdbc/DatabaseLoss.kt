package org.rsmod.api.db.jdbc

import java.io.IOException
import java.sql.SQLException

/** Tells a database that can't be reached (its world restarting, the link to it down) from a query that failed. */
public object DatabaseLoss {
    public fun isLoss(thrown: Throwable): Boolean =
        generateSequence(thrown) { it.cause?.takeIf { cause -> cause !== it } }
            .take(MAX_CAUSES)
            .flatMap { sequenceOf(it) + it.suppressed.asSequence() }
            .any { it is IOException || (it is SQLException && it.sqlState.orEmpty().let { state -> state.startsWith(CONNECTION_CLASS) || state in SHUTDOWN_STATES }) }

    private const val MAX_CAUSES = 8

    /** SQLSTATE class 08 (connection exceptions); then admin_shutdown, crash_shutdown, cannot_connect_now. */
    private const val CONNECTION_CLASS = "08"
    private val SHUTDOWN_STATES = setOf("57P01", "57P02", "57P03")
}
