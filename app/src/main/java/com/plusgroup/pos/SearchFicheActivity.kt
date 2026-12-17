package com.plusgroup.pos

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.google.gson.Gson
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.plusgroup.pos.databinding.ActivitySearchFicheBinding
import com.plusgroup.pos.network.ApiClient
import com.plusgroup.pos.network.models.VerifyTicketResult
import com.plusgroup.pos.printer.PrinterManager
import com.plusgroup.pos.ui.FicheDetailSheet
import com.plusgroup.pos.util.TenantBranding
import kotlinx.coroutines.launch

/**
 * "Chache Fich" — pa nimewo, oswa pa SCAN:
 *  • Bouton SCAN → kamera a li QR/kòd-ba ki sou fich enprime a.
 *  • POS SUNMI ki gen eskanè entegre: eskanè a "tape" nimewo a nan chan an
 *    epi peze ENTER → rechèch la fèt otomatikman.
 * Rezilta a parèt nan yon bèl fèy detay ak MENM aksyon ak "Mes fiches":
 * PEYE / ELIMINE / REJWE / ENPRIME (kopi).
 */
class SearchFicheActivity : BaseActivity() {

    companion object {
        const val EXTRA_FICHE = "EXTRA_FICHE"
        const val EXTRA_SCAN = "EXTRA_SCAN"
    }

    private lateinit var binding: ActivitySearchFicheBinding
    private val printerManager: PrinterManager by lazy { PrinterManager(applicationContext) }
    private val moneyFormat = com.plusgroup.pos.util.Money.format()
    private var cachedCompanyName: String? = null
    private var cachedVendeur: String? = null

    private val scanLauncher = registerForActivityResult(ScanContract()) { result ->
        val code = result?.contents?.trim()
        if (code.isNullOrEmpty()) return@registerForActivityResult
        val fiche = extractFicheNumber(code)
        binding.etTicket.setText(fiche)
        openFiche(fiche)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySearchFicheBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnScan.setOnClickListener { startScan() }

        binding.etTicket.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE ||
                event?.keyCode == KeyEvent.KEYCODE_ENTER
            ) {
                searchTicket()
                true
            } else {
                false
            }
        }
        binding.btnSearchIcon.setOnClickListener { searchTicket() }
        binding.tvResult.text = "Eskane kòd ba (oswa QR) ki sou fich la, oswa tape nimewo fich la."

        intent.getStringExtra(EXTRA_FICHE)?.let {
            binding.etTicket.setText(it)
            openFiche(it)
        }
        if (intent.getBooleanExtra(EXTRA_SCAN, false) && savedInstanceState == null) startScan()
    }

    private fun startScan() {
        val options = ScanOptions()
            .setPrompt("Mete kòd ba oswa QR ki sou fich la nan kare a")
            .setBeepEnabled(true)
            .setOrientationLocked(true)
            .setCaptureActivity(ScanActivity::class.java)
        scanLauncher.launch(options)
    }

    private fun searchTicket() {
        val raw = binding.etTicket.text.toString().trim()
        if (raw.isEmpty()) {
            Toast.makeText(this, com.plusgroup.pos.util.Lang.tr("Antre nimewo fich la, oswa peze SCAN"), Toast.LENGTH_SHORT).show()
            return
        }
        openFiche(extractFicheNumber(raw))
    }

    private fun openFiche(ficheNumber: String) {
        (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(binding.etTicket.windowToken, 0)
        // Tikè PARYAJ (PP + 8 chif) → ekran Paryaj la (verifye / peye)
        if (ficheNumber.trim().uppercase().matches(Regex("PP\\d{8}"))) {
            startActivity(android.content.Intent(this, ParyajActivity::class.java)
                .putExtra(ParyajActivity.EXTRA_CODE, ficheNumber.trim().uppercase()))
            return
        }
        binding.tvResult.text = "Fich #${FicheDetailSheet.formatFicheNo(ficheNumber)}"
        // Menm bouton ak "Mes fiches": Rejwe + Enprime (Peye / Elimine yo nan fèy la deja)
        FicheDetailSheet.show(
            this,
            ficheNumber,
            FicheDetailSheet.Actions(
                onReplay = { detail -> replayFiche(detail) },
                onPrint = { detail -> printFiche(detail) },
            ),
        )
    }

    // ==================== REJWE (menm jan ak Mes fiches) ====================
    private fun replayFiche(detail: VerifyTicketResult) {
        val prefill = detail.lines.orEmpty().map {
            mapOf(
                "numero" to (it.numero ?: ""),
                "price" to (it.amount ?: 0.0),
                "game" to (it.gameType ?: ""),
                "option" to (it.option ?: ""),
            )
        }.distinctBy { "${it["numero"]}|${it["game"]}|${it["option"]}" }
        if (prefill.isEmpty()) {
            Toast.makeText(this, com.plusgroup.pos.util.Lang.tr("Fich sa a pa gen liy pou rejwe."), Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(Intent(this, NewFicheActivity::class.java).apply {
            putExtra("PREFILL_DRAW_NAME", detail.drawName ?: detail.lines?.firstOrNull()?.drawName)
            putExtra("PREFILL_LINES_JSON", Gson().toJson(prefill))
        })
    }

    // ==================== ENPRIME (kopi fich la, menm fòma ak Mes fiches) ====================
    private fun categoryOf(numero: String): String = when {
        numero.contains("*") -> "MA"
        numero.length == 2 -> "BO"
        numero.length == 3 -> "LT"
        numero.length == 4 -> "L4"
        numero.length == 5 -> "L5"
        else -> "BO"
    }

    private fun printFiche(detail: VerifyTicketResult) {
        val lines = detail.lines.orEmpty()
        fun codeOf(l: com.plusgroup.pos.network.models.VerifyLine): String =
            if (com.plusgroup.pos.util.FreeMariage.isFree(l.gameType)) com.plusgroup.pos.util.FreeMariage.CODE
            else categoryOf(l.numero ?: "")
        fun numeroOf(l: com.plusgroup.pos.network.models.VerifyLine): String {
            val n = l.numero ?: "—"
            val opt = l.option?.trimStart('0')?.takeIf { it.isNotEmpty() }
            return if (opt != null) "$n (O$opt)" else n
        }
        fun amountOf(l: com.plusgroup.pos.network.models.VerifyLine): String =
            com.plusgroup.pos.util.FreeMariage.amountText(l.gameType, l.amount, moneyFormat)

        val total = lines.sumOf { it.amount ?: 0.0 }
        val printLines = lines.map { Triple(codeOf(it), numeroOf(it), amountOf(it)) }
        val byDraw = lines.groupBy { it.drawName ?: detail.drawName ?: "—" }
        val sections = if (byDraw.size > 1) byDraw.map { (name, ls) ->
            com.plusgroup.pos.printer.ReceiptSection(
                drawName = name,
                drawTotal = moneyFormat.format(ls.sumOf { it.amount ?: 0.0 }),
                lines = ls.map { l -> Triple(codeOf(l), numeroOf(l), amountOf(l)) },
            )
        } else null
        val ficheNo = detail.ficheNumber ?: detail.ticketNumber ?: "—"

        lifecycleScope.launch {
            ensureCompanyInfoCached()
            printerManager.connect {
                runOnUiThread {
                    if (!printerManager.isReady()) {
                        Toast.makeText(this@SearchFicheActivity, com.plusgroup.pos.util.Lang.tr("Enprimant pa konekte."), Toast.LENGTH_LONG).show()
                        return@runOnUiThread
                    }
                    printerManager.printFicheReceipt(
                        companyName = cachedCompanyName ?: "PLUS GROUP",
                        promoLine = TenantBranding.address.orEmpty(),
                        phone = TenantBranding.phone.orEmpty(),
                        // Ajan ki te vann fich la (si se yon lòt ajan), sinon ajan sa a
                        vendeur = detail.agent ?: cachedVendeur ?: "—",
                        dateTimeText = com.plusgroup.pos.util.Dates.receipt(detail.soldAt),
                        ficheNumber = ficheNo,
                        drawName = detail.drawName ?: lines.firstOrNull()?.drawName ?: "—",
                        drawTotal = moneyFormat.format(total),
                        lines = printLines,
                        grandTotal = moneyFormat.format(total),
                        footerMessage = listOfNotNull(TenantBranding.message?.takeIf { it.isNotBlank() }, "KOPI FICH").joinToString("\n"),
                        qrData = ficheNo,
                        sections = sections,
                    )
                    Toast.makeText(this@SearchFicheActivity, com.plusgroup.pos.util.Lang.tr("Fich voye bay enprimant lan"), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private suspend fun ensureCompanyInfoCached() {
        TenantBranding.ensureCached(applicationContext)
        lifecycleScope.launch { TenantBranding.load(applicationContext) }
        TenantBranding.companyName?.let { cachedCompanyName = it.uppercase() }
        TenantBranding.vendeur?.let { cachedVendeur = it }
        if (cachedCompanyName != null) return
        try {
            val profile = ApiClient.getService(applicationContext).getProfile().body()?.data
            cachedCompanyName = profile?.tenantName?.uppercase()
            cachedVendeur = profile?.branchName ?: profile?.fullName
        } catch (_: Exception) { /* valè default */ }
    }

    /**
     * QR ki sou fich la gen nimewo a AK tirè yo ("7939-1006-5118"), jan l
     * anrejistre a. Avan, nou te retire tirè yo → fich la pa t jwenn.
     * Kounye a: 12 chif (ak oswa san tirè/espas) → fòma "XXXX-XXXX-XXXX".
     */
    private fun extractFicheNumber(code: String): String {
        val trimmed = code.trim()
        val digits = trimmed.filter { it.isDigit() }
        val looksNumeric = trimmed.matches(Regex("[0-9 -]+"))
        val candidate = when {
            looksNumeric -> digits
            else -> Regex("\\d{4}-?\\d{4}-?\\d{4}").find(trimmed)?.value?.filter { it.isDigit() } ?: return trimmed
        }
        return if (candidate.length == 12) {
            "${candidate.substring(0, 4)}-${candidate.substring(4, 8)}-${candidate.substring(8)}"
        } else {
            trimmed
        }
    }
}
