package com.plusgroup.pos.util

/**
 * Drapo devan chak tiraj (ekran sèlman, PA sou fich enprime a — enprimant tèmik la pa ka enprime emoji):
 * tiraj Repiblik Dominikèn (rd) → 🇩🇴, tout lòt tiraj yo (Etazini) → 🇺🇸.
 */
object DrawFlag {
    fun of(rd: Boolean?): String = if (rd == true) "🇩🇴" else "🇺🇸"
    fun label(name: String?, rd: Boolean?): String = "${of(rd)}  ${name ?: "—"}"
}
