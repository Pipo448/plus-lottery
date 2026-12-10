package com.plusgroup.pos.util

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.Normalizer
import java.util.Locale

/**
 * Fòma kòb pou TOUT APK a: "10 000,00".
 *
 * Poukisa: DecimalFormat("#,##0.00") san senbòl eksplisit swiv lang aparèy la.
 * Sou yon telefòn an fransè, separatè mil yo se yon "espas fen" (U+202F) —
 * enprimant tèmik yo pa konnen karaktè sa a, yo enprime "10ʎ ? 00," sou fich la.
 * Isit la separatè yo fiks: espas nòmal (ASCII) + vigil.
 */
object Money {
    private val symbols: DecimalFormatSymbols = DecimalFormatSymbols(Locale.US).apply {
        groupingSeparator = ' '
        decimalSeparator = ','
    }

    /** Nouvo DecimalFormat (pa pataje: DecimalFormat pa thread-safe). */
    fun format(): DecimalFormat = DecimalFormat("#,##0.00", symbols)

    fun fmt(value: Number?): String = format().format(value?.toDouble() ?: 0.0)

    /**
     * Tèks pou enprimant tèmik: tout kalite espas espesyal → espas nòmal,
     * tirè/apostwòf "bèl" → ASCII, epi AKSAN YO RETIRE (é → e, ç → c, ò → o…).
     * Poukisa: anpil enprimant (SUNMI InnerPrinter, enprimant Bluetooth chinwa) rete sou
     * kodpaj GBK: "gagné" te soti "gagn茅", "Merçi" → "Mer彝i". An ASCII, tout enprimant li l byen.
     */
    /** "gagné Merçi Ayiti 🇭🇹" → "gagne Merci Ayiti " — sèlman karaktè ASCII enprimant yo konnen */
    private val MARKS = Regex("\\p{Mn}+")
    fun asciiOnly(text: String): String {
        val base = MARKS.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "")
        val sb = StringBuilder(base.length)
        for (ch in base) sb.append(if (ch.code in 0x20..0x7E || ch == '\n') ch else if (Character.isSurrogate(ch)) "" else ' ')
        return sb.toString()
    }

    fun printable(text: String): String {
        if (text.isEmpty()) return text
        val sb = StringBuilder(text.length)
        // Tèks antrepriz la ka gen "d\\'avoir" (apostwòf ki chape): retire "\\"
        val clean = text.replace("\\'", "'").replace("\\\"", "\"")
        for (ch in Normalizer.normalize(clean, Normalizer.Form.NFC)) {
            sb.append(
                when (ch) {
                    ' ', ' ', ' ', ' ', ' ', ' ', ' ' -> ' '
                    '​', '‌', '‍', '﻿' -> ""
                    '‐', '‑', '‒', '–', '—', '−' -> '-'
                    '‘', '’', 'ʼ' -> '\''
                    '“', '”' -> '"'
                    '…' -> "..."
                    '→' -> "->"
                    '×' -> "x"
                    '«', '»' -> '"'
                    'œ' -> "oe"
                    'Œ' -> "OE"
                    else -> ch
                }
            )
        }
        return asciiOnly(sb.toString())
    }
}
