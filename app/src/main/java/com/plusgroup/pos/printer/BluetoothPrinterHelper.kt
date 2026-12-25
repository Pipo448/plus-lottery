package com.plusgroup.pos.printer

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.util.Log
import java.io.OutputStream
import java.util.UUID

/**
 * Enprimant tèmik EKSTÈN ki konekte pa Bluetooth, itilize pwotokòl ESC/POS
 * estanda. Sa mache ak PRESKE TOUT enprimant tèmik Bluetooth ki egziste
 * (san bezwen SDK manifaktirè espesyal) — e li mache sou NENPÒT aparèy
 * Android (telefòn òdinè kou POS klon ki pa gen SDK entegre pa yo).
 *
 * Itilizatè a dwe "PÈ" (pair) enprimant lan nan Paramèt Bluetooth telefòn
 * nan yon fwa anvan, apre sa app la ka konekte avè l otomatikman.
 */
class BluetoothPrinterHelper {

    private var socket: BluetoothSocket? = null
    private var outputStream: OutputStream? = null

    // Dènye enprimant ki te konekte — pou re-konekte otomatikman si l te tonbe
    private var lastDevice: BluetoothDevice? = null

    // Lè l pa null, write() mete done yo la epi tout resi a voye an YON SÈL kou
    private var batch: java.io.ByteArrayOutputStream? = null

    /** Moman enprimant lan ta dwe fin enprime dènye done n te voye yo. */
    @Volatile private var busyUntil = 0L

    /** Tann enprimant lan fin enprime anvan n fèmen sokèt la (sinon fen fich la ka koupe). */
    fun waitDrain() {
        val left = busyUntil - System.currentTimeMillis()
        if (left > 0) sleepQuiet(left)
    }

    private fun sleepQuiet(ms: Long) {
        try { Thread.sleep(ms) } catch (_: InterruptedException) { }
    }

    // Dènye mesaj erè a — pèmèt UI a montre l dirèkteman san bezwen Logcat/USB.
    var lastError: String? = null
        private set

    /**
     * Lè l pa null, bit ESC/POS yo ale nan enprimant ENTEGRE a (sèvis "recieptservice" POS
     * Q2 / Q2i…) olye pou yo ale sou Bluetooth. Menm resi yo, menm fòma.
     */
    var inner: ReceiptServicePrinter? = null

    val isConnected: Boolean
        get() = inner?.isBound ?: (socket?.isConnected == true)

    /**
     * Lis tout aparèy Bluetooth ki DEJA pè ak telefòn/POS la.
     * Filtre pa non si w vle (egzanp: enprimant yo souvan gen "Printer",
     * "POS", "BT" nan non yo).
     */
    @SuppressLint("MissingPermission")
    fun getPairedDevices(): List<BluetoothDevice> {
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: return emptyList()
        return adapter.bondedDevices?.toList() ?: emptyList()
    }

    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice): Boolean {
        disconnect()
        lastError = null
        lastDevice = device

        // Yon rechèch Bluetooth an kou ka anpeche/ralanti anpil koneksyon RFCOMM.
        val adapter = BluetoothAdapter.getDefaultAdapter()
        try {
            if (adapter?.isDiscovering == true) adapter.cancelDiscovery()
        } catch (_: Exception) {
        }

        // 1. Eseye metòd "ofisyèl" SEGURIZE a (via rechèch SDP sou UUID SPP la).
        try {
            val socket = device.createRfcommSocketToServiceRecord(SPP_UUID)
            socket.connect()
            this.socket = socket
            this.outputStream = socket.outputStream
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Metòd segurize echwe, m ap eseye ensekirize...", e)
            lastError = "Segurize: ${e.javaClass.simpleName} — ${e.message}"
        }

        // 2. Eseye vèsyon ENSEKIRIZE UUID SPP la — sa rezoud pifò erè
        //    "read failed, socket might closed or timeout" ak enprimant
        //    bon mache ki pa konplete koupláj (bonding) Android la kòrèkteman.
        try {
            val insecureSocket = device.createInsecureRfcommSocketToServiceRecord(SPP_UUID)
            insecureSocket.connect()
            this.socket = insecureSocket
            this.outputStream = insecureSocket.outputStream
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Metòd ensekirize echwe tou, m ap eseye fallback (kanal 1)...", e)
            lastError = (lastError ?: "") + " | Ensekirize: ${e.javaClass.simpleName} — ${e.message}"
        }

        // 3. Fallback final: koneksyon dirèk sou kanal RFCOMM 1 via refleksyon.
        return try {
            val fallbackSocket = device.javaClass
                .getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                .invoke(device, 1) as BluetoothSocket
            fallbackSocket.connect()
            this.socket = fallbackSocket
            this.outputStream = fallbackSocket.outputStream
            true
        } catch (e: Exception) {
            Log.e(TAG, "Fallback (kanal 1) echwe tou — enprimant la pa reponn.", e)
            lastError = (lastError ?: "") + " | Kanal1: ${e.javaClass.simpleName} — ${e.message}"
            disconnect()
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun connectByAddress(macAddress: String): Boolean {
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: return false
        val device = adapter.getRemoteDevice(macAddress) ?: return false
        return connect(device)
    }

    fun disconnect() {
        waitDrain()
        try {
            outputStream?.close()
            socket?.close()
        } catch (_: Exception) {
        }
        outputStream = null
        socket = null
    }

    private fun write(bytes: ByteArray) {
        val b = batch
        if (b != null) {
            b.write(bytes)
            return
        }
        trySend(bytes)
    }

    private fun trySend(bytes: ByteArray): Boolean {
        inner?.let { svc ->
            val ok = svc.send(bytes)
            if (!ok) lastError = svc.lastError
            return ok
        }
        val out = outputStream ?: return false
        return try {
            // Voye an ti moso ak ti poz: anpil enprimant (Bluetooth bon mache,
            // kèk modèl POS) gen yon ti tanpon epi yo pa jere "flow control" —
            // si n voye tout resi a an yon sèl kou, rès la pèdi (ti bout fich).
            var off = 0
            while (off < bytes.size) {
                val end = minOf(bytes.size, off + BT_CHUNK)
                out.write(bytes, off, end - off)
                out.flush()
                off = end
                if (off < bytes.size) sleepQuiet(BT_PAUSE_MS)
            }
            // Tan estime pou enprimant lan fin enprime sa n voye a
            busyUntil = System.currentTimeMillis() + minOf(DRAIN_MAX_MS, bytes.size / BYTES_PER_MS + 300L)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Echèk voye done bay enprimant la", e)
            lastError = "Voye: ${e.javaClass.simpleName} — ${e.message}"
            disconnect() // koneksyon an mouri: pwochen fwa n ap re-konekte
            false
        }
    }

    /**
     * Prepare tout resi a nan memwa, epi voye l an yon sèl kou (pi rapid).
     * Si koneksyon an te tonbe (enprimant etenn/rale), re-konekte yon fwa
     * epi re-voye l otomatikman.
     */
    fun batched(block: () -> Unit): Boolean {
        val buf = java.io.ByteArrayOutputStream()
        batch = buf
        try {
            block()
        } finally {
            batch = null
        }
        val bytes = buf.toByteArray()
        if (bytes.isEmpty()) return true
        if (trySend(bytes)) return true
        val device = lastDevice ?: return false
        return connect(device) && trySend(bytes)
    }

    fun printTestReceipt() {
        write(ESC_INIT)
        write(alignCenter())
        write(boldOn())
        write(textLine("PLUS GROUP"))
        write(boldOff())
        write(textLine("Tès enprimant Bluetooth — tout bon!"))
        write(feed(3))
        write(cutPaper())
    }

    fun printTicketReceipt(
        companyName: String,
        drawName: String,
        ticketNumber: String,
        numbers: String,
        betAmount: String,
        footerMessage: String,
    ) {
        write(ESC_INIT)
        write(alignCenter())
        write(boldOn())
        write(textLine(companyName))
        write(boldOff())
        write(textLine("BONNE CHANCE!"))
        write(feed(1))

        write(alignLeft())
        write(textLine("Tiraj: $drawName"))
        write(textLine("Tikè No: $ticketNumber"))
        write(textLine("Nimewo: $numbers"))
        write(textLine("Montan: $betAmount HTG"))
        write(feed(1))

        write(alignCenter())
        write(textLine(footerMessage))
        write(feed(4))
        write(cutPaper())
    }

    /**
     * Enprime yon Fich konplè, nan menm fòma resi bolèt tradisyonèl la:
     * tèt konpayi, telefòn, vandè/sikisal, dat/lè, nimewo Fich, tiraj +
     * total pa tiraj, liy yo (kòd 2-lèt + nimewo + pri, aliyen an kolòn),
     * total final, mesaj pye paj, ak yon kòd QR pou verifye Fich la.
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
        val secs = sections?.takeIf { it.isNotEmpty() } ?: listOf(ReceiptSection(drawName, drawTotal, lines))
        write(ESC_INIT)
        write(sizeMode()) // Mon compte → "Gwosè enprimant"
        write(alignCenter())
        if (logo != null) {
            // Pa gen liy vid apre logo a: non bolèt la kole anba l
            write(rasterImage(logo))
        }
        write(boldOn())
        write(textLine(companyName))
        write(boldOff())
        if (promoLine.isNotBlank()) write(textLine(promoLine))
        if (phone.isNotBlank()) write(textLine("${ReceiptLabels.tel}: $phone"))
        // Non ajan an anlè fich la
        if (vendeur.isNotBlank() && vendeur != "—") {
            write(boldOn())
            write(textLine("${ReceiptLabels.agent}: $vendeur"))
            write(boldOff())
        }
        // Nimewo POS la (panel responsab la → Ajan → Nimewo POS)
        com.plusgroup.pos.util.TenantBranding.posNumber?.let { no ->
            write(boldOn())
            write(textLine("POS: $no"))
            write(boldOff())
        }
        write(textLine("Ticket: $dateTimeText"))
        write(feed(1))
        write(alignLeft())
        write(textLine("${ReceiptLabels.fiche}: $ficheNumber"))
        write(textLine("-".repeat(ReceiptLabels.lineWidth)))

        secs.forEachIndexed { idx, sec ->
            if (idx > 0) write(feed(1))
            // Non tiraj la sèlman (total la parèt yon sèl fwa anba)
            write(textLine(sec.drawName))
            // Liy yo ranje pa jwèt: BO → MA → L3 → L4 → L5 → MG, ak separatè ant gwoup yo
            val groups = ReceiptLabels.groupByGame(sec.lines)
            val colRows = if (columns) ReceiptLabels.columnRowsGrouped(groups, ReceiptLabels.lineWidth) else emptyList()
            if (colRows.isNotEmpty()) {
                // 2 kolòn: mwens papye
                for (row in colRows) write(textLine(row))
            } else {
                groups.forEachIndexed { gi, g ->
                    if (gi > 0) write(textLine("-".repeat(ReceiptLabels.lineWidth)))
                    for ((code, numero, prix) in g) {
                        write(textLine(twoColumnLine("$code   $numero", prix, ReceiptLabels.lineWidth)))
                    }
                }
            }
        }

        write(textLine("-".repeat(ReceiptLabels.lineWidth)))
        if (secs.size > 1) write(textLine(ReceiptLabels.draws(secs.size)))
        // TOTAL: touswit anba dènye separatè a, an gra, wotè doub sèlman (lajè nòmal):
        // li pi vizib san l pa twò gwo, epi montan an kole sou bò dwat.
        write(alignLeft())
        write(byteArrayOf(0x1B, 0x21, 0x00, 0x1D, 0x21, 0x00)) // tout gwosè nòmal anvan
        write(boldOn())
        write(byteArrayOf(0x1B, 0x21, 0x18)) // gra + wotè doub
        write(textLine(twoColumnLine(ReceiptLabels.total, grandTotal, 32))) // font A: 32 karaktè sou 58 mm
        // Retounen nan gwosè nòmal (ESC ! 0 + GS ! 0): kèk enprimant (GOOJPRT…)
        // kenbe wotè/lajè doub la si se sèlman ESC ! ki voye.
        write(byteArrayOf(0x1B, 0x21, 0x00, 0x1D, 0x21, 0x00))
        write(boldOff())
        write(sizeMode())

        write(alignCenter())
        if (footerMessage.isNotBlank()) {
            // Gwosè nòmal, koupe sou MO antye ("pa / yable" pa separe ankò)
            for (l in ReceiptLabels.wrapWords(footerMessage, ReceiptLabels.lineWidth)) write(textLine(l))
        }

        // Kòd ba OLYE kòd QR (mwens papye). QR sèlman si kòd ba a pa posib.
        // Mon compte → "Kòd ba sou fich": aktive → yon kòd ba; etenn → PA GEN OKENN KÒD.
        val bc = ReceiptLabels.barcodeData(ficheNumber)
        if (bc != null) {
            write(alignCenter())
            write(itfBarcode(bc))
        }
        write(normalMode())

        // Ase papye pou kòd ba a depase ba pou chire a (enprimant san lam)
        write(feed(4))
        write(cutPaper())
    }

    /**
     * Enprime yon RAPÒ jenerik — menm fòma ak
     * `SunmiPrinterHelper.printReportReceipt()`.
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
        write(ESC_INIT)
        write(alignCenter())
        if (logo != null) {
            write(rasterImage(logo))
            write(feed(1))
        }
        write(boldOn())
        write(textLine(companyName))
        write(boldOff())
        if (branchCode.isNotBlank()) write(textLine(branchCode))
        if (phone.isNotBlank()) write(textLine("Tel: $phone"))
        if (agent.isNotBlank()) {
            write(boldOn())
            write(textLine("Ajan: $agent"))
            write(boldOff())
        }
        write(textLine(reportTitle))
        write(feed(1))

        write(alignLeft())
        for ((label, value) in headerLines) {
            write(textLine("$label: $value"))
        }
        write(textLine(DASHES))
        for ((label, value) in bodyFields) {
            write(textLine(twoColumnLine("$label:", value)))
        }
        if (footerFields.isNotEmpty()) {
            write(textLine(DASHES))
            for ((label, value) in footerFields) {
                write(textLine(twoColumnLine("$label:", value)))
            }
        }

        write(feed(3))
        write(cutPaper())
    }

    /** TIKÈ PARYAJ — menm fòma ak `SunmiPrinterHelper.printParyajReceipt()`. */
    fun printParyajReceipt(r: ParyajReceipt, logo: Bitmap? = null) {
        write(ESC_INIT)
        write(alignCenter())
        if (logo != null) {
            write(rasterImage(logo))
            write(feed(1))
        }
        val width = ReceiptLabels.lineWidth
        fun emit(line: ReceiptLine) {
            write(if (line.center) alignCenter() else alignLeft())
            // BIG = wotè doub (lajè pa chanje → menm kantite karaktè sou liy lan)
            if (line.style == ReceiptLine.Style.BIG) write(byteArrayOf(0x1B, 0x21, 0x10)) else write(sizeMode())
            if (line.style != ReceiptLine.Style.N) write(boldOn())
            if (line.style == ReceiptLine.Style.PICK) write(byteArrayOf(0x1B, 0x47, 0x01)) // doub enpresyon → pi fonse
            write(textLine(line.text))
            if (line.style == ReceiptLine.Style.PICK) write(byteArrayOf(0x1B, 0x47, 0x00))
            if (line.style != ReceiptLine.Style.N) write(boldOff())
            write(normalMode())
        }
        ParyajReceiptFormat.body(r, width).forEach(::emit)
        val qr = r.qrData
        if (!qr.isNullOrBlank()) {
            write(feed(1))
            write(alignCenter())
            write(qrCode(qr, 6))
            write(feed(1))
        }
        ParyajReceiptFormat.after(r, width).forEach(::emit)
        write(alignLeft())
        write(feed(3))
        write(cutPaper())
    }

    // Aliyen tèks agoch ak yon valè adwat sou menm liy, ak espas ki
    // ranpli ant yo (sipoze lajè papye ~32 karaktè, 58mm estanda).
    private fun twoColumnLine(left: String, right: String, width: Int = 32): String {
        val space = width - left.length - right.length
        return if (space > 0) left + " ".repeat(space) + right else "$left $right"
    }

    // Kòmand ESC/POS estanda pou enprime yon kòd QR (fonksyon 165/"GS ( k").
    // Sipòte pa prèske tout enprimant tèmik jenerik ki egziste.
    private fun qrCode(data: String, moduleSize: Int = 5): ByteArray {
        val bytes = data.toByteArray(Charsets.UTF_8)
        val storeLen = bytes.size + 3
        val pL = (storeLen and 0xFF).toByte()
        val pH = ((storeLen shr 8) and 0xFF).toByte()

        val out = java.io.ByteArrayOutputStream()
        // Chwazi modèl QR (modèl 2)
        out.write(byteArrayOf(0x1D, 0x28, 0x6B, 0x04, 0x00, 0x31, 0x41, 0x32, 0x00))
        // Gwosè module a
        out.write(byteArrayOf(0x1D, 0x28, 0x6B, 0x03, 0x00, 0x31, 0x43, moduleSize.toByte()))
        // Nivo koreksyon erè (48 = L)
        out.write(byteArrayOf(0x1D, 0x28, 0x6B, 0x03, 0x00, 0x31, 0x45, 0x30))
        // Estoke done yo
        out.write(byteArrayOf(0x1D, 0x28, 0x6B, pL, pH, 0x31, 0x50, 0x30))
        out.write(bytes)
        // Enprime kòd la
        out.write(byteArrayOf(0x1D, 0x28, 0x6B, 0x03, 0x00, 0x31, 0x51, 0x30))
        return out.toByteArray()
    }

    // Kòd ba ITF (GS k m=70): wotè 80, lajè 2, chif yo enprime anba
    private fun itfBarcode(digits: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write(byteArrayOf(0x1D, 0x68, 80))          // GS h — wotè
        out.write(byteArrayOf(0x1D, 0x77, 2))           // GS w — lajè
        out.write(byteArrayOf(0x1D, 0x48, 2))           // GS H — tèks anba
        out.write(byteArrayOf(0x1D, 0x6B, 70, digits.length.toByte()))
        out.write(digits.toByteArray(Charsets.US_ASCII))
        return out.toByteArray()
    }

    // Gwosè lèt: gwo = wotè doub (ESC ! 0x10), piti = font B (ESC M 1, ~42 karaktè)
    private fun sizeMode(): ByteArray = when (com.plusgroup.pos.util.TenantRules.printSize) {
        "gwo" -> byteArrayOf(0x1B, 0x21, 0x10)
        "piti" -> if (ReceiptLabels.noFontB) byteArrayOf(0x1B, 0x21, 0x00) else byteArrayOf(0x1B, 0x4D, 0x01)
        else -> byteArrayOf(0x1B, 0x21, 0x00)
    }

    private fun normalMode(): ByteArray = byteArrayOf(0x1B, 0x21, 0x00, 0x1B, 0x4D, 0x00)

    // --- Kòmand ESC/POS debaz ---

    private fun textLine(text: String): ByteArray =
        (com.plusgroup.pos.util.Money.printable(text) + "\n").toByteArray(Charsets.UTF_8)

    // Imaj nwa/blan an ESC/POS (GS v 0): 1 bit pa pwen, 8 pwen pa okte
    // Imaj nwa/blan an ESC/POS (GS v 0): 1 bit pa pwen, 8 pwen pa okte.
    // Nou koupe imaj la an bann 24 liy: kèk enprimant pa ka resevwa yon gwo
    // imaj nan yon sèl kòmand (yo sote rès fich la apre logo a).
    private fun rasterImage(bmp: Bitmap): ByteArray {
        val w = bmp.width
        val h = bmp.height
        val bytesPerRow = (w + 7) / 8
        val out = java.io.ByteArrayOutputStream()
        val row = IntArray(w)
        var y0 = 0
        while (y0 < h) {
            val bh = minOf(RASTER_BAND, h - y0)
            out.write(byteArrayOf(0x1D, 0x76, 0x30, 0x00,
                (bytesPerRow and 0xFF).toByte(), ((bytesPerRow shr 8) and 0xFF).toByte(),
                (bh and 0xFF).toByte(), ((bh shr 8) and 0xFF).toByte()))
            for (y in y0 until y0 + bh) {
                bmp.getPixels(row, 0, w, 0, y, w, 1)
                for (bx in 0 until bytesPerRow) {
                    var b = 0
                    for (bit in 0 until 8) {
                        val x = bx * 8 + bit
                        if (x < w) {
                            val c = row[x]
                            val dark = Color.alpha(c) > 128 &&
                                (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000 < 128
                            if (dark) b = b or (0x80 shr bit)
                        }
                    }
                    out.write(b)
                }
            }
            y0 += bh
        }
        return out.toByteArray()
    }

    private fun alignLeft(): ByteArray = byteArrayOf(0x1B, 0x61, 0x00)
    private fun alignCenter(): ByteArray = byteArrayOf(0x1B, 0x61, 0x01)
    private fun boldOn(): ByteArray = byteArrayOf(0x1B, 0x45, 0x01)
    private fun boldOff(): ByteArray = byteArrayOf(0x1B, 0x45, 0x00)
    private fun feed(lines: Int): ByteArray = ByteArray(lines) { 0x0A }
    private fun cutPaper(): ByteArray = byteArrayOf(0x1D, 0x56, 0x42, 0x00)

    companion object {
        private const val TAG = "BluetoothPrinterHelper"
        private const val BT_CHUNK = 512          // okte pa moso
        private const val BT_PAUSE_MS = 25L       // poz ant moso yo
        private const val BYTES_PER_MS = 6        // ~vitès enpresyon estime
        private const val DRAIN_MAX_MS = 4000L
        private const val RASTER_BAND = 24        // liy pa bann imaj
        private const val DASHES = "--------------------------------"
        private const val ESC_INIT_BYTE: Byte = 0x1B
        private val ESC_INIT = byteArrayOf(ESC_INIT_BYTE, 0x40) // ESC @ = reinisyalize enprimant

        // UUID estanda Serial Port Profile (SPP) — itilize pa prèske tout
        // enprimant tèmik Bluetooth ki egziste.
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }
}