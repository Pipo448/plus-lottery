package com.plusgroup.pos.printer

import android.content.ComponentName
import android.graphics.Bitmap
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.RemoteException
import android.util.Log
import woyou.aidlservice.jiuiv5.IWoyouService
import woyou.aidlservice.jiuiv5.ICallback
import com.plusgroup.pos.util.Money

/**
 * Kouch entegrasyon ak sèvis enprimant SUNMI a.
 *
 * IMPÒTAN: Sa a mache SÈLMAN sou aparèy SUNMI (li itilize sèvis sistèm
 * "woyou.aidlservice.jiuiv5" ki deja enstale nan ROM SUNMI a). Li p ap
 * mache sou lòt telefòn/tablèt Android òdinè.
 *
 * Ou dwe telechaje vrè fichye `IWoyouService.aidl` la nan pòtal devlopè
 * SUNMI a epi mete l nan:
 *   app/src/main/aidl/woyou/aidlservice/jiuiv5/IWoyouService.aidl
 * anvan pwojè a ka konpile.
 *
 * NÒT TEKNIK enpòtan (aprè anpil tès sou yon aparèy SUNMI V2 reyèl,
 * API 25 / Android 7.1.1):
 * 1. `printText()` senp SANS font eksplisit sanble itilize yon codaj CJK
 *    (Chinwa) pa default sou ansyen sèvis sa a — li fè tèks Latin/Kreyòl
 *    vin defòme an senbòl Chinwa (mojibake) san jete okenn erè. SÈL
 *    `printTextWithFont()` jere codaj Latin kòrèkteman, kidonk nou sèvi
 *    ak li pou TOUT liy, pa jis kèk grenn.
 * 2. `printerInit()` bezwen yon délè pi long (~200ms) anvan premye
 *    kòmand tèks la, paske sèvis la sanble bezwen "chaje" font/codaj la;
 *    san sa, premye karaktè(s) yo ka rete defòme menm ak printTextWithFont.
 * 3. Chak kòmand AIDL swiv pa yon ti délè (~50ms) — san sa, "race
 *    condition" fè premye karaktè yon liy vin defòme lè l swiv yon
 *    lineWrap() twò vit.
 * 4. Tout sekans enprime a egzekite sou yon THREAD SEPARE (pa sou
 *    main/UI thread), paske Thread.sleep() itilize pou jere pwoblèm anwo
 *    yo ta jele ekran an si l te egzekite sou main thread.
 * 5. `lineWrap()` final la dwe ase gwo (8, pa 3-5) pou fè tout rès fich
 *    la fizikman soti anvan koupe a, sinon dènye pati a rete "kwense"
 *    anndan mekanis enprimant lan.
 */
// Tout tèks pase pa la: espas espesyal (U+202F…) → espas nòmal, sinon
// enprimant lan enprime fatra ("10ʎ ? 00,") olye de chif yo.
//
// ALIYMAN "LOJISYÈL": sou SUNMI V2, setAlignment() pa mache — li enprime "厐" epi
// tèks la rete agoch. Kidonk nou PA JANM rele l: setAlign() sonje sèlman
// aliyman an (0 agoch, 1 santre, 2 adwat), epi printSafe() mete espas devan chak
// liy dapre gwosè font lan. Logo, Total, kòd ba ak QR yo se imaj lajè papye a,
// deja santre. Sa mache pou TOUT resi (fich, rapò, peman, kopi…) ak tout
// modèl SUNMI (V2, V2s, V2 Pro, P2…).
@Volatile private var softAlign = 0
private const val PAPER_DOTS = 384

private fun alignText(text: String, size: Float): String {
    if (softAlign == 0) return text
    // Font SUNMI a: lajè yon karaktè ≈ mwatye wotè li (24 px → 32 karaktè sou 384 pwen)
    val width = (PAPER_DOTS / (size * 0.5f)).toInt().coerceAtLeast(8)
    val out = StringBuilder()
    val parts = text.split('\n')
    parts.forEachIndexed { i, raw ->
        val line = raw.trim()
        if (line.isNotEmpty()) {
            val chunks = if (line.length > width) ReceiptLabels.wrapWords(line, width) else listOf(line)
            chunks.forEachIndexed { j, c ->
                val pad = (width - c.length).coerceAtLeast(0)
                out.append(" ".repeat(if (softAlign == 2) pad else pad / 2)).append(c)
                if (j < chunks.size - 1) out.append('\n')
            }
        }
        if (i < parts.size - 1) out.append('\n')
    }
    return out.toString()
}

private fun IWoyouService.printSafe(text: String, typeface: String?, size: Float, cb: ICallback?) =
    printTextWithFont(alignText(Money.printable(text), size), typeface, size, cb)

class SunmiPrinterHelper(private val context: Context) {

    // Tout resi yo pase youn apre lòt (egz. plizyè fich pou plizyè tiraj):
    // yo pa janm melanje sou papye a.
    private val printQueue = java.util.concurrent.Executors.newSingleThreadExecutor()


    private var woyouService: IWoyouService? = null
    var isConnected: Boolean = false
        private set

    // Plizyè ekran ka tann koneksyon an an menm tan
    private val pendingCallbacks = mutableListOf<() -> Unit>()
    @Volatile private var binding = false

    private fun flushCallbacks() {
        val list = synchronized(pendingCallbacks) { pendingCallbacks.toList().also { pendingCallbacks.clear() } }
        list.forEach { cb -> try { cb() } catch (e: Exception) { Log.e(TAG, "Callback enprimant", e) } }
    }

    private val connService = object : ServiceConnection {
        override fun onServiceDisconnected(name: ComponentName?) {
            woyouService = null
            isConnected = false
            binding = false
            Log.w(TAG, "Sèvis enprimant SUNMI a dekonekte")
        }

        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            woyouService = IWoyouService.Stub.asInterface(service)
            isConnected = true
            binding = false
            Log.i(TAG, "Sèvis enprimant SUNMI a konekte")
            flushCallbacks()
        }
    }

    /**
     * Konekte ak sèvis enprimant SUNMI a. Rele sa nan onCreate() ekran an,
     * epi tann `onReady` anvan w eseye enprime.
     */
    fun connect(onReady: (() -> Unit)? = null) {
        // Deja konekte → enprime touswit (pa re-konekte chak fich)
        if (isConnected && woyouService != null) {
            onReady?.invoke()
            return
        }
        if (onReady != null) synchronized(pendingCallbacks) { pendingCallbacks.add(onReady) }
        if (binding) return // yon koneksyon deja an kou: callback la ap rele apre
        binding = true
        try {
            val intent = Intent()
            intent.setPackage("woyou.aidlservice.jiuiv5")
            intent.action = "woyou.aidlservice.jiuiv5.IWoyouService"
            val ok = context.bindService(intent, connService, Context.BIND_AUTO_CREATE)
            if (!ok) {
                binding = false
                flushCallbacks()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Echèk konekte ak sèvis enprimant SUNMI a", e)
            binding = false
            flushCallbacks()
        }
    }

    fun disconnect() {
        if (isConnected) {
            try {
                context.unbindService(connService)
            } catch (e: Exception) {
                Log.e(TAG, "Echèk dekonekte", e)
            }
            isConnected = false
        }
    }


    /**
     * Liy vid ANDAN fich la. Pa itilize lineWrap(1) la: sou SUNMI V2 (Android 7),
     * premye tèks ki vini apre yon lineWrap() soti ak 1-2 karaktè chinwa
     * ("≤厂NEO LOTTO", "≤Fiche"…). Yon "\n" nòmal pa gen pwoblèm sa a.
     */
    private fun blankLine(svc: IWoyouService) {
        svc.printSafe("\n", null, fs(24f), null)
        pause(40)
    }

    /** Ti délè ant chak kòmand AIDL — evite "race condition" mojibake. */
    private fun pause(ms: Long = 30) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
            // Pa gwo zafè si sa entèwonp — kontinye kanmenm.
        }
    }

    /**
     * Enprime yon tès senp — itilize sa pou verifye entegrasyon an mache
     * anvan w bati resi konplè tikè yo. Egzekite sou yon thread separe.
     */
    /**
     * Fòse kodpaj karaktè enprimant lan sou PC437 (Standard Europe/USA) via
     * yon kòmand ESC/POS brit: ESC t 0 (0x1B 0x74 0x00). Sa rezoud pwoblèm
     * "mojibake" (tèks Latin ki tradui an senbòl Chinwa) ki rive lè
     * enprimant lan rete sou yon kodpaj GBK/CJK pa default.
     */
    // ATANSYON: voye l SÈLMAN touswit apre printerInit(), anvan okenn imaj.
    // Apre yon logo / Total / kòd ba, sèvis V2 a trete imaj la pita, men
    // kòmand sa a pase anvan epi li enprime yon "厐" bò kote imaj la.
    private fun forceLatinCodepage(svc: IWoyouService) {
        try {
            svc.sendRAWData(byteArrayOf(0x1B, 0x74, 0x00), null)
        } catch (e: RemoteException) {
            Log.e(TAG, "Echèk fòse kodpaj Latin", e)
        }
    }

    fun printTestReceipt() {
        val svc = woyouService ?: run {
            Log.w(TAG, "Enprimant pa konekte — pa ka enprime")
            return
        }
        printQueue.execute {
            Log.e(TAG, "=== MAKI_VESYON_9 EGZEKITE (printTestReceipt) ===")
            try {
                svc.printerInit(null); softAlign = 0
                pause(120) // délè apre init pou font/codaj la chaje
                forceLatinCodepage(svc)
                pause(60)

                setAlign(1)
                pause()

                svc.printSafe("PLUS GROUP\n", null, 28f, null)
                pause()

                svc.printSafe("Test enprimant - tout bon\n", null, 24f, null)
                pause()

                tailFeed(svc, REPORT_TAIL_LINES) // rapò / resi: 4 liy an tèks apre dènye liy lan
                pause(300) // ase tan pou motè papye a fin fè tout avans lan anvan koupe
                svc.cutpaper(null)
            } catch (e: RemoteException) {
                Log.e(TAG, "Echèk enprime tès la", e)
            }
        }
    }

    /**
     * Enprime yon resi tikè bolèt. Egzekite sou yon thread separe.
     */
    fun printTicketReceipt(
        companyName: String,
        drawName: String,
        ticketNumber: String,
        numbers: String,
        betAmount: String,
        footerMessage: String,
    ) {
        val svc = woyouService ?: run {
            Log.w(TAG, "Enprimant pa konekte — pa ka enprime")
            return
        }
        printQueue.execute {
            try {
                svc.printerInit(null); softAlign = 0
                pause(120)
                forceLatinCodepage(svc)
                pause(60)

                setAlign(1)
                pause()
                svc.printSafe("$companyName\n", null, 28f, null)
                pause()
                svc.printSafe("BONNE CHANCE!\n", null, 24f, null)
                pause()
                blankLine(svc)
                pause()

                setAlign(0)
                pause()
                svc.printSafe("Tiraj: $drawName\n", null, 24f, null)
                pause()
                svc.printSafe("Tikè No: $ticketNumber\n", null, 24f, null)
                pause()
                svc.printSafe("Nimewo: $numbers\n", null, 24f, null)
                pause()
                svc.printSafe("Montan: $betAmount HTG\n", null, 24f, null)
                pause()
                blankLine(svc)
                pause()

                setAlign(1)
                pause()
                printQr(svc, ticketNumber)
                pause()
                blankLine(svc)
                pause()
                svc.printSafe("$footerMessage\n", null, 24f, null)
                pause()

                tailFeed(svc, REPORT_TAIL_LINES) // rapò / resi: 4 liy an tèks apre dènye liy lan
                pause(300) // ase tan pou motè papye a fin fè tout avans lan anvan koupe
                svc.cutpaper(null)
            } catch (e: RemoteException) {
                Log.e(TAG, "Echèk enprime resi tikè a", e)
            }
        }
    }

    /**
     * Enprime yon Fich konplè, nan menm fòma resi bolèt tradisyonèl la
     * (menm fòma ak `BluetoothPrinterHelper.printFicheReceipt`).
     * Egzekite sou yon thread separe pou l pa jele ekran an.
     */
    fun printFicheReceipt(
        companyName: String,
        promoLine: String,
        phone: String,
        vendeur: String,
        dateTimeText: String,
        ficheNumber: String,
        drawName: String,
        drawTotal: String,
        lines: List<Triple<String, String, String>>, // (kòd, nimewo, pri fòmate)
        grandTotal: String,
        footerMessage: String,
        qrData: String?,
        logo: Bitmap? = null,
        sections: List<ReceiptSection>? = null,
        columns: Boolean = false,
    ) {
        // Fich plizyè tiraj: yon seksyon pou chak tiraj
        val secs = sections?.takeIf { it.isNotEmpty() } ?: listOf(ReceiptSection(drawName, drawTotal, lines))
        val svc = woyouService ?: run {
            Log.w(TAG, "Enprimant pa konekte — pa ka enprime")
            return
        }
        printQueue.execute {
            Log.e(TAG, "=== MAKI_VESYON_9 EGZEKITE (printFicheReceipt) ===")
            try {
                svc.printerInit(null); softAlign = 0
                pause(120) // délè apre init pou font/codaj la chaje
                forceLatinCodepage(svc)
                pause(60)

                // Logo tenant lan (Mon compte → Paramètres)
                // PA GEN setAlignment() sou fich la: sou SUNMI V2 kòmand sa a pa mache
                // (li enprime "厐" epi tèks la rete agoch). Logo a deja santre nan
                // imaj la (lajè papye a), tèks yo santre ak espas, kòd ba a se yon imaj.
                if (logo != null) {
                    try {
                        // Pa gen liy vid apre logo a: non bolèt la kole anba l
                        svc.printBitmap(logo, null); pause(150)
                        pause(120)
                    } catch (e: Exception) {
                        Log.w(TAG, "Logo a pa t enprime", e)
                    }
                }

                printCentered(svc, companyName, 28f)
                if (promoLine.isNotBlank()) printCentered(svc, promoLine, 24f)
                if (phone.isNotBlank()) printCentered(svc, "${ReceiptLabels.tel}: $phone", 24f)
                // Non ajan an anlè fich la, byen vizib
                if (vendeur.isNotBlank() && vendeur != "—") printCentered(svc, "${ReceiptLabels.agent}: $vendeur", 26f)
                // Nimewo POS la (panel responsab la → Ajan → Nimewo POS)
                com.plusgroup.pos.util.TenantBranding.posNumber?.let { no -> printCentered(svc, "POS: $no", 26f) }
                printCentered(svc, "Ticket: $dateTimeText", 24f)
                blankLine(svc)
                pause()

                svc.printSafe("${ReceiptLabels.fiche}: $ficheNumber\n", null, fs(24f), null)
                pause()
                svc.printSafe("-".repeat(ReceiptLabels.lineWidth) + "\n", null, fs(24f), null)
                pause()
                secs.forEachIndexed { idx, sec ->
                    if (idx > 0) {
                        blankLine(svc)
                        pause()
                    }
                    // Non tiraj la sèlman (total la parèt yon sèl fwa anba)
                    svc.printSafe("${sec.drawName}\n", null, fs(26f), null)
                    pause()
                    // Liy yo ranje pa jwèt: BO → MA → L3 → L4 → L5 → MG, ak separatè ant gwoup yo
                    val groups = ReceiptLabels.groupByGame(sec.lines)
                    val colRows = if (columns) ReceiptLabels.columnRowsGrouped(groups, ReceiptLabels.lineWidth) else emptyList()
                    if (colRows.isNotEmpty()) {
                        // 2 kolòn: mwens papye
                        for (row in colRows) {
                            svc.printSafe(row + "\n", null, fs(24f), null)
                            pause()
                        }
                    } else {
                        groups.forEachIndexed { gi, g ->
                            if (gi > 0) {
                                svc.printSafe("-".repeat(ReceiptLabels.lineWidth) + "\n", null, fs(24f), null)
                                pause()
                            }
                            for ((code, numero, prix) in g) {
                                svc.printSafe(twoColumnLine("$code   $numero", prix, ReceiptLabels.lineWidth) + "\n", null, fs(24f), null)
                                pause()
                            }
                        }
                    }
                }

                svc.printSafe("-".repeat(ReceiptLabels.lineWidth) + "\n", null, fs(24f), null)
                pause()
                if (secs.size > 1) {
                    svc.printSafe(ReceiptLabels.draws(secs.size) + "\n", null, fs(24f), null)
                    pause()
                }
                // TOTAL: touswit anba dènye liy separatè a, GWO, AN GRA, montan an
                // kole sou bò dwat (menm lajè ak liy "----" yo). Li desinen kòm
                // imaj: sou V2 a, ESC E (gra) pa mache epi lajè font 32 la pa egzak.
                val totalBmp = totalLineBitmap(ReceiptLabels.total, grandTotal)
                if (totalBmp != null) {
                    svc.printBitmap(totalBmp, null)
                    pause(150)
                } else {
                    svc.printSafe(twoColumnLine(ReceiptLabels.total, grandTotal, totalWidth()) + "\n", null, fs(32f), null)
                    pause()
                }

                if (footerMessage.isNotBlank()) {
                    // Koupe sou MO antye ("fois", "Merci" pa separe ankò), chak liy santre
                    printCentered(svc, footerMessage, 24f)
                }

                // Mon compte → "Kòd ba sou fich": aktive → kòd ba; etenn → pa gen kòd.
                val bc = ReceiptLabels.barcodeData(ficheNumber)
                var barcodeOk = false
                if (bc != null) {
                    try {
                        // Kòd ba ITF desinen kòm IMAJ santre (lajè papye a): printBarCode
                        // mande setAlignment pou l santre, e sa pa mache sou V2.
                        // Pa gen nimewo anba kòd ba a: nimewo fich la deja anlè fich la.
                        val bmp = itfBitmap(bc)
                        if (bmp != null) svc.printBitmap(bmp, null)
                        else svc.printBarCode(bc, 5, 70, 2, 0, null) // 5 = ITF (rezèv)
                        pause(250)
                        barcodeOk = true
                    } catch (e: Exception) {
                        Log.w(TAG, "Kòd ba a pa t enprime", e)
                    }
                }
                // QR sèlman si kòd ba a AKTIVE men enprimant lan pa t ka fè l.
                // Si "Kòd ba sou fich" etenn → pa gen okenn kòd sou fich la.
                if (bc != null && !barcodeOk && !qrData.isNullOrBlank()) {
                    printQr(svc, qrData)
                    pause()
                    blankLine(svc)
                    pause()
                }

                // Papye pou kòd ba a pase ba pou chire a nèt (V2 pa gen lam).
                // Liy vid an TÈKS (pa lineWrap): yo pase nan menm fil ak kòd ba a,
                // kidonk papye a pa ka avanse anvan kòd ba a fin enprime.
                tailFeed(svc)
                svc.cutpaper(null)
            } catch (e: RemoteException) {
                Log.e(TAG, "Echèk enprime Fich la", e)
            }
        }
    }

    /**
     * Enprime yon RAPÒ jenerik (Rapport partiel, Fin tirage, Fiche
     * gagnant, Transactions, Fich elimine) nan menm fòma ak resi DVN
     * Lotto a: antèt konpayi santre, kèk liy antèt agoch (Date/Vendeur/
     * Pos...), yon liy `----`, epi chan "Etikèt: Valè" aliyen an 2 kolòn.
     * `footerFields` opsyonèl ajoute yon dezyèm seksyon apre yon dezyèm
     * liy `----` (itil pou Depot/Retrait/Balance nan F.TIRAGE).
     */
    fun printReportReceipt(
        companyName: String,
        branchCode: String,
        phone: String,
        reportTitle: String,
        headerLines: List<Pair<String, String>>,
        bodyFields: List<Pair<String, String>>,
        footerFields: List<Pair<String, String>> = emptyList(),
        agent: String = "",
        logo: Bitmap? = null,
    ) {
        val svc = woyouService ?: run {
            Log.w(TAG, "Enprimant pa konekte — pa ka enprime")
            return
        }
        printQueue.execute {
            try {
                svc.printerInit(null); softAlign = 0
                pause(120)
                forceLatinCodepage(svc)
                pause(60)

                // Logo + non tenant lan, menm jan ak fich yo
                if (logo != null) {
                    try {
                        setAlign(1)
                        pause()
                        svc.printBitmap(logo, null); pause(150)
                        pause(120)
                        blankLine(svc)
                        pause()
                    } catch (e: Exception) {
                        Log.w(TAG, "Logo a pa t enprime", e)
                    }
                }
                setAlign(1)
                pause()
                svc.printSafe("$companyName\n", null, 28f, null)
                pause()
                if (branchCode.isNotBlank()) {
                    svc.printSafe("$branchCode\n", null, 24f, null)
                    pause()
                }
                if (phone.isNotBlank()) {
                    svc.printSafe("Tel: $phone\n", null, 24f, null)
                    pause()
                }
                if (agent.isNotBlank()) {
                    svc.printSafe("Ajan: $agent\n", null, 26f, null)
                    pause()
                }
                svc.printSafe("$reportTitle\n", null, 26f, null)
                pause()
                blankLine(svc)
                pause()

                setAlign(0)
                pause()
                for ((label, value) in headerLines) {
                    svc.printSafe("$label: $value\n", null, 24f, null)
                    pause()
                }

                svc.printSafe("$DASHES\n", null, 24f, null)
                pause()
                for ((label, value) in bodyFields) {
                    svc.printSafe(twoColumnLine("$label:", value) + "\n", null, 24f, null)
                    pause()
                }

                if (footerFields.isNotEmpty()) {
                    svc.printSafe("$DASHES\n", null, 24f, null)
                    pause()
                    for ((label, value) in footerFields) {
                        svc.printSafe(twoColumnLine("$label:", value) + "\n", null, 24f, null)
                        pause()
                    }
                }

                tailFeed(svc, REPORT_TAIL_LINES) // rapò / resi: 4 liy an tèks apre dènye liy lan
                pause(300) // ase tan pou motè papye a fin fè tout avans lan anvan koupe
                svc.cutpaper(null)
            } catch (e: RemoteException) {
                Log.e(TAG, "Echèk enprime rapò a", e)
            }
        }
    }

    /**
     * TIKÈ PARYAJ (Parye Plis+): fòma dedye (ParyajReceiptFormat) — chak match
     * sou pwòp liy li, seleksyon agoch / kòt adwat, GEN POSIB an gwo, QR kòd la.
     */
    fun printParyajReceipt(r: ParyajReceipt, logo: Bitmap? = null) {
        val svc = woyouService ?: run {
            Log.w(TAG, "Enprimant pa konekte — pa ka enprime")
            return
        }
        printQueue.execute {
            try {
                svc.printerInit(null); softAlign = 0
                pause(120)
                forceLatinCodepage(svc)
                pause(60)
                if (logo != null) {
                    try {
                        setAlign(1); pause()
                        svc.printBitmap(logo, null); pause(150); pause(120)
                        blankLine(svc); pause()
                    } catch (e: Exception) {
                        Log.w(TAG, "Logo a pa t enprime", e)
                    }
                }
                val width = ReceiptLabels.lineWidth
                fun emit(line: ReceiptLine) {
                    setAlign(if (line.center) 1 else 0); pause()
                    val bold = line.style != ReceiptLine.Style.N
                    val dark = line.style == ReceiptLine.Style.PICK
                    if (bold) { try { svc.sendRAWData(byteArrayOf(0x1B, 0x45, 0x01), null) } catch (_: Exception) {}; pause() }
                    // PICK: doub enpresyon (ESC G 1) → sa kliyan an jwe a soti pi fonse
                    if (dark) { try { svc.sendRAWData(byteArrayOf(0x1B, 0x47, 0x01), null) } catch (_: Exception) {}; pause() }
                    val size = if (line.style == ReceiptLine.Style.BIG) fs(34f) else fs(24f)
                    svc.printSafe(line.text + "\n", null, size, null); pause()
                    if (dark) { try { svc.sendRAWData(byteArrayOf(0x1B, 0x47, 0x00), null) } catch (_: Exception) {}; pause() }
                    if (bold) { try { svc.sendRAWData(byteArrayOf(0x1B, 0x45, 0x00), null) } catch (_: Exception) {}; pause() }
                }
                ParyajReceiptFormat.body(r, width).forEach(::emit)
                val qr = r.qrData
                if (!qr.isNullOrBlank()) {
                    blankLine(svc); pause()
                    setAlign(1); pause()
                    printQr(svc, qr); pause(120)
                    blankLine(svc); pause()
                }
                ParyajReceiptFormat.after(r, width).forEach(::emit)
                tailFeed(svc)
                pause(80)
                svc.cutpaper(null)
            } catch (e: RemoteException) {
                Log.e(TAG, "Echèk enprime tikè paryaj la", e)
            }
        }
    }

    // Aliyen tèks agoch ak yon valè adwat sou menm liy (menm lojik ak
    // BluetoothPrinterHelper, sipoze lajè ~32 karaktè).
    /** Gwosè lèt dapre Mon compte → "Gwosè enprimant" (piti / nòmal / gwo). */
    // Papye apre kòd ba a: V2 a pa gen lam koupe — moun nan chire papye a sou
    // ba metal la (5 liy an tèks apre kòd ba a).
    private val TAIL_LINES = 5

    // Rapò, resi peman, kopi…: 4 liy apre dènye tèks la (lineWrap(12) te pase anvan
    // tèks la fin enprime sou V2 a, kidonk papye a te koupe twò raz).
    private val REPORT_TAIL_LINES = 4

    private fun tailFeed(svc: IWoyouService, lines: Int = TAIL_LINES) {
        svc.printSafe("\n".repeat(lines), null, fs(24f), null)
        pause(120)
    }

    private fun fs(v: Float): Float = v * com.plusgroup.pos.util.TenantRules.printScale

    /** Kantite karaktè sou liy TOTAL la (font 32 olye de 24 → mwens karaktè). */
    /**
     * Liy TOTAL la kòm imaj (384 pwen = lajè papye 58 mm): "Total" agoch,
     * montan an adwat, an gra, pi gwo pase rès fich la.
     */
    private fun totalLineBitmap(label: String, amount: String): Bitmap? = try {
        val w = 384
        val size = 34f * com.plusgroup.pos.util.TenantRules.printScale
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            textSize = size
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
            isFakeBoldText = true
        }
        val fm = paint.fontMetrics
        val h = (fm.descent - fm.ascent + 6).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.drawColor(android.graphics.Color.WHITE)
        val y = 3 - fm.ascent
        val amt = Money.printable(amount)
        c.drawText(Money.printable(label), 2f, y, paint)
        c.drawText(amt, w - 2f - paint.measureText(amt), y, paint)
        bmp
    } catch (e: Exception) {
        Log.w(TAG, "Total bitmap", e); null
    }

    /** Sonje aliyman an sèlman (pa voye kòmand bay enprimant lan — gade alignText). */
    private fun setAlign(a: Int) { softAlign = a.coerceIn(0, 2) }

    /** QR kòm imaj santre sou lajè papye a (printQRCode bezwen setAlignment pou santre). */
    private fun printQr(svc: IWoyouService, data: String) {
        val bmp = try {
            val side = 220
            val m = com.google.zxing.qrcode.QRCodeWriter().encode(data, com.google.zxing.BarcodeFormat.QR_CODE, side, side,
                mapOf(com.google.zxing.EncodeHintType.MARGIN to 1))
            val b = Bitmap.createBitmap(PAPER_DOTS, side, Bitmap.Config.ARGB_8888)
            b.eraseColor(android.graphics.Color.WHITE)
            val x0 = (PAPER_DOTS - side) / 2
            for (y in 0 until side) for (x in 0 until side) if (m[x, y]) b.setPixel(x0 + x, y, android.graphics.Color.BLACK)
            b
        } catch (e: Exception) { Log.w(TAG, "QR bitmap", e); null }
        if (bmp != null) svc.printBitmap(bmp, null) else svc.printQRCode(data, 8, 0, null)
    }

    /**
     * Tèks SANTRE san setAlignment(): espas devan chak liy, dapre kantite karaktè
     * ki antre sou yon liy nan gwosè font sa a. Tèks long koupe sou mo antye.
     */
    private fun printCentered(svc: IWoyouService, text: String, size: Float) {
        val width = (ReceiptLabels.lineWidth * 24f / size).toInt().coerceAtLeast(8)
        for (l in ReceiptLabels.wrapWords(text, width)) {
            val pad = ((width - l.length) / 2).coerceAtLeast(0)
            svc.printSafe(" ".repeat(pad) + l + "\n", null, fs(size), null)
            pause()
        }
    }

    /**
     * Kòd ba ITF (Interleaved 2 of 5) kòm imaj, santre sou lajè papye a (384 pwen).
     * null si done yo pa valab (chif sèlman, kantite pè).
     */
    private fun itfBitmap(data: String, height: Int = 70): Bitmap? = try {
        if (data.isEmpty() || data.length % 2 != 0 || !data.all { it.isDigit() }) null else {
            val pat = arrayOf("nnwwn", "wnnnw", "nwnnw", "wwnnn", "nnwnw", "wnwnn", "nwwnn", "nnnww", "wnnwn", "nwnwn")
            val paper = 384
            // lajè liy fin / liy laj: pi gwo posib ki antre sou papye a
            var n = 3; var w = 7
            fun total(n: Int, w: Int) = 4 * n + (data.length / 2) * 2 * (3 * n + 2 * w) + (w + 2 * n)
            while (total(n, w) > paper - 24 && n > 1) { n -= 1; w = (n * 5 + 1) / 2 }
            val bars = ArrayList<Pair<Boolean, Int>>() // (nwa?, lajè)
            bars += true to n; bars += false to n; bars += true to n; bars += false to n // kòmansman
            for (i in data.indices step 2) {
                val a = pat[data[i] - '0']; val b = pat[data[i + 1] - '0']
                for (k in 0 until 5) {
                    bars += true to (if (a[k] == 'w') w else n)
                    bars += false to (if (b[k] == 'w') w else n)
                }
            }
            bars += true to w; bars += false to n; bars += true to n // fen
            val tot = bars.sumOf { it.second }
            val bmp = Bitmap.createBitmap(paper, height, Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(bmp)
            c.drawColor(android.graphics.Color.WHITE)
            val paint = android.graphics.Paint().apply { color = android.graphics.Color.BLACK; style = android.graphics.Paint.Style.FILL }
            var x = (paper - tot) / 2
            for ((black, bw) in bars) {
                if (black) c.drawRect(x.toFloat(), 0f, (x + bw).toFloat(), height.toFloat(), paint)
                x += bw
            }
            bmp
        }
    } catch (e: Exception) {
        Log.w(TAG, "ITF bitmap", e); null
    }

    private fun totalWidth(): Int = (ReceiptLabels.lineWidth * 24) / 32

    private fun twoColumnLine(left: String, right: String, width: Int = 32): String {
        val space = width - left.length - right.length
        return if (space > 0) left + " ".repeat(space) + right else "$left $right"
    }

    companion object {
        private const val TAG = "SunmiPrinterHelper"
        private const val DASHES = "--------------------------------"
    }
}