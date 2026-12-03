package com.plusgroup.pos.util

import java.util.Date

/**
 * LÈ SÈVÈ A (pa lè telefòn nan).
 *
 * Kèk POS gen move lè oswa move zòn (egz. lè a 6 è an avans): resi a te enprime
 * "03/Dec 12:13 AM" pou yon fich ki vann 02/Dec 6:13 PM. Kounye a chak repons sèvè a
 * (header HTTP "Date") ajiste yon dekalaj, epi tout dat ki enprime / ki chwazi tiraj yo
 * kalkile ak lè sèvè a, an lè Ayiti (Dates.HAITI) — kèlkeswa lè ak zòn telefòn nan.
 */
object ServerClock {
    @Volatile private var offsetMs: Long = 0L
    @Volatile var synced: Boolean = false
        private set

    /** Rele l ak header "Date" chak repons HTTP (ApiClient: resp.headers.getDate("Date")). */
    fun syncFromHttpDate(date: Date?) {
        val t = date?.time ?: return
        offsetMs = t - System.currentTimeMillis()
        synced = true
    }

    fun nowMs(): Long = System.currentTimeMillis() + offsetMs
    fun now(): Date = Date(nowMs())
    /** Dekalaj ant telefòn nan ak sèvè a (minit) — pou avèti ajan an si lè POS la move */
    fun driftMinutes(): Long = offsetMs / 60_000L
}
