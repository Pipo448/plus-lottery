package com.plusgroup.pos.printer

import com.plusgroup.pos.util.TenantRules

/**
 * Mo ki sou fich enprime a dapre Mon compte → "Lang fich la".
 * "Ticket" (dat/lè) rete menm jan nan tout lang (jan sa te mande a).
 */
object ReceiptLabels {
    private val lang get() = TenantRules.lang

    val agent: String get() = when (lang) { "fr" -> "Vendeur"; "en" -> "Agent"; "es" -> "Vendedor"; else -> "Ajan" }
    val fiche: String get() = when (lang) { "en" -> "Ticket No"; "es" -> "Boleto"; else -> "Fiche" }
    val total: String get() = "Total"
    val tel: String get() = when (lang) { "es" -> "Tel"; else -> "Tel" }

    fun draws(n: Int): String = when (lang) {
        "fr" -> "$n tirages"
        "en" -> "$n draws"
        "es" -> "$n sorteos"
        else -> "$n tiraj"
    }

    /**
     * true pandan n ap enprime sou yon enprimant ki PA gen font B (Q2/Q2i/H10…):
     * "piti" vin nòmal (32 karaktè), sinon tout liy yo kase an 2.
     */
    @Volatile var noFontB: Boolean = false

    /** Lajè yon liy (karaktè) dapre gwosè enprimant lan. */
    val lineWidth: Int get() = when (TenantRules.printSize) {
        "gwo" -> 26
        "piti" -> if (noFontB) 32 else 37 // Sunmi: lèt 0.85×; Bluetooth: font B (gen plas pou 42)
        else -> 32
    }

    /** Antèt kolòn yo lè resi a an 2 kolòn. */
    val colPlay: String get() = when (lang) { "fr" -> "BOULE"; "en" -> "PLAY"; "es" -> "JUGADA"; else -> "BOUL" }
    val colAmount: String get() = when (lang) { "fr" -> "MISE"; "en" -> "AMOUNT"; "es" -> "MONTO"; else -> "KOB" }

    /**
     * RESI AN 2 KOLÒN (Paramèt → "Resi an 2 kolòn"): pou ekonomize papye.
     *
     *   BOUL        KOB  BOUL        KOB
     *   05            3  50            3
     *   30*93    GRATIS  25312-1   2 000
     *
     * - Chak gwoup jwèt gen kòd li anlè l (BO, MA, LT, L4, L5, MG).
     * - Opsyon an kole ak nimewo a: "25312 (O1)" → "25312-1".
     * - ",00" retire sou montan won yo: "2 000,00" → "2 000".
     * - Kolòn gòch la plen anvan (lekti anwo → anba, apre sa kolòn dwat la).
     * - Si yon liy pa antre nan mwatye a, lis la vid → resi a rete sou 1 kolòn.
     */
    // ---------------------------------------------------------------------
    // Lòd jwèt yo sou fich la (kèlkeswa lòd ajan an te tape yo):
    //   BO → MA → L3 (LT) → L4 → L5 → MG, ak yon liy separatè ant chak gwoup.
    private val GAME_ORDER = mapOf("BO" to 0, "MA" to 1, "LT" to 2, "L3" to 2, "L4" to 3, "L5" to 4, "MG" to 5)
    private fun rank(code: String) = GAME_ORDER[code.trim().uppercase()] ?: 6

    /** Liy yo ranje pa jwèt (lòd la anwo a), separe an gwoup. Lòd ajan an rete anndan chak gwoup. */
    fun groupByGame(lines: List<Triple<String, String, String>>): List<List<Triple<String, String, String>>> =
        lines.withIndex()
            .sortedWith(compareBy({ rank(it.value.first) }, { it.index }))
            .map { it.value }
            .groupBy { rank(it.first) }
            .values.toList()

    /** Kòd jwèt la anlè chak gwoup sou fich 2 kolòn: BO, MA, LT, L4, L5, MG (menm nan tout lang). */
    fun gameTitle(code: String): String = when (val c = code.trim().uppercase()) {
        "L3" -> "LT"
        else -> c
    }

    /** Koupe yon tèks an liy ki pa depase [width] karaktè, SAN koupe yon mo an de. */
    fun wrapWords(text: String, width: Int): List<String> {
        val out = ArrayList<String>()
        for (para in text.split('\n')) {
            var line = StringBuilder()
            for (word in para.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }) {
                var wd = word
                while (wd.length > width) {
                    if (line.isNotEmpty()) { out += line.toString(); line = StringBuilder() }
                    out += wd.take(width); wd = wd.drop(width)
                }
                if (line.isEmpty()) line.append(wd)
                else if (line.length + 1 + wd.length <= width) line.append(' ').append(wd)
                else { out += line.toString(); line = StringBuilder(wd) }
            }
            if (line.isNotEmpty()) out += line.toString()
        }
        return out
    }

    /**
     * 2 kolòn, gwoup pa gwoup: antèt kolòn yo yon sèl fwa anlè, epi chak gwoup
     * gen kòd jwèt li (BO, MA, LT, L4, L5, MG) ak yon liy "-" ant gwoup yo.
     * Lis vid = fè 1 kolòn.
     */
    fun columnRowsGrouped(groups: List<List<Triple<String, String, String>>>, width: Int): List<String> {
        val out = ArrayList<String>()
        groups.forEachIndexed { gi, g ->
            val rows = columnRows(g, width)
            if (rows.isEmpty()) return emptyList()
            if (gi == 0) out += rows.first() else out += "-".repeat(width)
            out += gameTitle(g.first().first)
            out += rows.drop(1)
        }
        return out
    }

    fun columnRows(lines: List<Triple<String, String, String>>, width: Int): List<String> {
        if (lines.isEmpty()) return emptyList()
        val gap = 2
        val half = (width - gap) / 2
        fun cell(left: String, right: String): String {
            val space = half - left.length - right.length
            return if (space > 0) left + " ".repeat(space) + right else "$left $right"
        }
        val cells = lines.map { t ->
            val numero = t.second.replace(Regex("""\s*\(O(\d+)\)"""), "-$1").trim()
            val amount = t.third.trim().removeSuffix(",00").removeSuffix(".00")
            cell(numero, amount)
        }
        // Yon liy pa antre nan mwatye papye a (egz. enprimant "gwo"): pa koupe
        // nimewo a — kite resi a sou 1 kolòn (lis vid = moun ki rele a fè 1 kolòn).
        if (cells.any { it.length > half }) return emptyList()
        val rows = (lines.size + 1) / 2
        val out = ArrayList<String>(rows + 1)
        out += cell(colPlay, colAmount).padEnd(half) + " ".repeat(gap) + cell(colPlay, colAmount)
        for (i in 0 until rows) {
            val a = cells[i].padEnd(half)
            val j = i + rows
            out += if (j < cells.size) a + " ".repeat(gap) + cells[j] else a.trimEnd()
        }
        return out
    }

    /**
     * Kòd ba ITF: sèlman chif, kantite pè (nimewo fich bolèt 12 chif).
     * Panèl antrepriz la → Mon compte → "Barecode":
     *   • oui → fich bolèt la gen YON kòd ba (pa gen kòd QR);
     *   • non → fich la PA GEN OKENN KÒD (ni QR ni kòd ba).
     * Kamera eskanè app la li kòd ba a (12 chif → XXXX-XXXX-XXXX).
     */
    fun barcodeData(ficheNumber: String): String? {
        val digits = ficheNumber.filter { it.isDigit() }
        return digits.takeIf { TenantRules.printBarcode && it.length >= 6 && it.length % 2 == 0 }
    }
}
