package com.plusgroup.pos

import android.os.Bundle
import android.view.LayoutInflater
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.plusgroup.pos.databinding.ActivitySettingsBinding
import com.plusgroup.pos.databinding.ItemSettingsRowBinding
import com.plusgroup.pos.databinding.ItemSettingsSectionBinding
import com.plusgroup.pos.network.ApiClient
import com.plusgroup.pos.util.UiScale
import com.plusgroup.pos.util.PrintPrefs
import com.plusgroup.pos.util.Lang
import kotlinx.coroutines.launch

/**
 * "Paramèt" — konfigirasyon ajan + tenant.
 *
 * IMPÒTAN: Prime (Borlette/Loto3/4/5/Mariage) ak Boul bloke se REYÈLMAN
 * pa AJAN (chak ajan ka gen valè diferan). Men "Configuration Boule"
 * (kantite boul/mariaj/loto3/4/5) ak tout bouton ("Mariage automatique",
 * "Interval minute eliminer fiche", elatriye) soti nan `company_settings`
 * — sa yo se paramèt pou TOUT TENANT LAN, PA sèlman ajan sa a. Yo make
 * kòm "(tenan antye)" pou pa bay konfizyon.
 *
 * "Date expiration", "Limite gain", "Limite credit" pa AJAN PA EGZISTE
 * ankò nan backend Plus la — yo montre "n/a" pou kounye a.
 */
class SettingsActivity : BaseActivity() {

    private lateinit var binding: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.btnBack.setOnClickListener { finish() }

        binding.btnKont.setOnClickListener { com.plusgroup.pos.ui.AgentSheets.showAccount(this) }
        binding.btnTiraj.setOnClickListener { com.plusgroup.pos.ui.AgentSheets.showDraws(this) }
        binding.btnBoulKiSoti.setOnClickListener { showDrawResults() }
        binding.btnMizajou.setOnClickListener {
            com.plusgroup.pos.util.AppUpdate.check(this, lifecycleScope, manual = true)
        }

        addDisplaySizeRow()
        addReceiptColumnsRow()
        loadAll()
    }

    // Gwosè ekran (lokal sou aparèy la, pa soti sou sèvè a)
    private fun addDisplaySizeRow() {
        val scale = UiScale.get(this)
        val name = UiScale.OPTIONS.firstOrNull { it.first == scale }?.second ?: "Nòmal"
        val rowBinding = ItemSettingsRowBinding.inflate(
            LayoutInflater.from(this), binding.llSettingsContainer, false
        )
        rowBinding.tvLabel.text = "Gwosè ekran"
        rowBinding.tvValue.text = "$name  ›"
        rowBinding.tvValue.setTextColor(ContextCompat.getColor(this, R.color.pos_blue))
        rowBinding.root.isClickable = true
        rowBinding.root.isFocusable = true
        rowBinding.root.setOnClickListener { UiScale.showPicker(this) }
        binding.llSettingsContainer.addView(rowBinding.root)

        // Vèsyon APK ki enstale a (klike → tcheke mizajou)
        val v = ItemSettingsRowBinding.inflate(LayoutInflater.from(this), binding.llSettingsContainer, false)
        v.tvLabel.text = Lang.tr("Vèsyon APK")
        v.tvValue.text = "${com.plusgroup.pos.util.AppUpdate.installedName(this)}  ›"
        v.tvValue.setTextColor(ContextCompat.getColor(this, R.color.pos_blue))
        v.root.isClickable = true
        v.root.isFocusable = true
        v.root.setOnClickListener { com.plusgroup.pos.util.AppUpdate.check(this, lifecycleScope, manual = true) }
        binding.llSettingsContainer.addView(v.root)

        // Sa ki nouvo nan vèsyon sa a
        // Retire: pa montre detay mizajou yo bay ajan yo
        val notes = ""
        if (notes.isNotBlank()) {
            val n = ItemSettingsRowBinding.inflate(LayoutInflater.from(this), binding.llSettingsContainer, false)
            n.tvLabel.text = Lang.tr("Sa ki nouvo")
            n.tvValue.text = "›"
            n.tvValue.setTextColor(ContextCompat.getColor(this, R.color.pos_blue))
            n.root.isClickable = true
            n.root.isFocusable = true
            n.root.setOnClickListener {
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle(Lang.tr("Sa ki nouvo") + " — " + com.plusgroup.pos.util.AppUpdate.installedName(this))
                    .setMessage(notes)
                    .setPositiveButton(Lang.tr("OK"), null)
                    .show()
            }
            binding.llSettingsContainer.addView(n.root)
        }
    }

    // Resi an 2 kolòn (lokal sou aparèy la): mwens papye sou chak fich
    private fun addReceiptColumnsRow() {
        val rowBinding = ItemSettingsRowBinding.inflate(
            LayoutInflater.from(this), binding.llSettingsContainer, false
        )
        fun render() {
            val on = PrintPrefs.columns(this)
            rowBinding.tvValue.text = if (on) Lang.tr("AKTIF ✓") else Lang.tr("Non")
            rowBinding.tvValue.setTextColor(
                ContextCompat.getColor(this, if (on) R.color.pos_green else R.color.pos_blue)
            )
        }
        rowBinding.tvLabel.text = Lang.tr("Resi an 2 kolòn (ekonomize papye)")
        render()
        rowBinding.root.isClickable = true
        rowBinding.root.isFocusable = true
        rowBinding.root.setOnClickListener {
            val on = !PrintPrefs.columns(this)
            PrintPrefs.setColumns(this, on)
            render()
            Toast.makeText(
                this,
                if (on) Lang.tr("Fich yo ap enprime sou 2 kolòn.") else Lang.tr("Fich yo ap enprime sou 1 kolòn."),
                Toast.LENGTH_SHORT,
            ).show()
        }
        binding.llSettingsContainer.addView(rowBinding.root)
    }

    private fun showComingSoon() {
        Toast.makeText(this, com.plusgroup.pos.util.Lang.tr("Byento"), Toast.LENGTH_SHORT).show()
    }

    private fun showDrawResults() {
        com.plusgroup.pos.ui.DrawResultsSheet.show(this)
    }

    private fun loadAll() {
        lifecycleScope.launch {
            try {
                val api = ApiClient.getService(applicationContext)

                val profile = api.getProfile().body()?.data
                val prime = api.getPrime().body()?.data
                val blockedNumbers = api.getBlockedNumbers().body()?.data ?: emptyList()
                val settingsList = api.getCompanySettings().body()?.data ?: emptyList()
                val settingsMap = settingsList.associate { (it.key ?: "") to (it.value ?: "") }

                binding.llSettingsContainer.removeAllViews()
                addDisplaySizeRow()
                addReceiptColumnsRow()

                // ---- Enfòmasyon jeneral ----
                addRow("Bank", profile?.tenantName ?: "—")
                addRow("Succursal", formatWithStatus(profile?.branchName, profile?.branchStatus))
                addRow("Agent", formatWithStatus(profile?.fullName, profile?.status))
                addRow("Addresse", profile?.zoneAddress ?: "—")
                addRow("Device id", profile?.deviceId ?: "—")
                addRow("Date expiration", "n/a")
                addRow("Boul bloquer", "${blockedNumbers.size}")
                addRow("Identifiant", profile?.username ?: "—")
                addRow("Pourcentage", "${profile?.commissionRate ?: 0} %")
                addRow("Limite gain", "n/a")
                addRow("Limite credit", "n/a")

                // ---- Paramèt tenant antye (company_settings) ----
                addRow("Mariage gratuit (tenan antye)", settingsMap["mariage_gratuit"] ?: "—")
                addRow("Mariage automatique (tenan antye)", settingsMap["mariage_automatique"] ?: "—")
                addRow("Loto4 automatique (tenan antye)", settingsMap["lotto4_automatique"] ?: "—")
                addRow("Interval minute eliminer fiche (tenan antye)", settingsMap["interval_minute_eliminer_fiche"] ?: "—")

                // ---- Prime (pa AJAN — agent_prime_general) ----
                addSection("Prime (pa ajan)")
                addRow("Borlette", prime?.borlette ?: "—")
                addRow("Lotto 3", prime?.loto3 ?: "—")
                addRow("Lotto 4 (O1/O2/O3)", "${prime?.l4o1 ?: "—"} / ${prime?.l4o2 ?: "—"} / ${prime?.l4o3 ?: "—"}")
                addRow("Lotto 5 (O1/O2/O3)", "${prime?.l5o1 ?: "—"} / ${prime?.l5o2 ?: "—"} / ${prime?.l5o3 ?: "—"}")
                addRow("Mariage", prime?.mariage ?: "—")

                // ---- Configuration Boule (tenan antye) ----
                addSection("Configuration Boule (tenan antye)")
                addRow("Kantite boul", settingsMap["kantite_boul"] ?: "—")
                addRow("Kantite mariaj", settingsMap["kantite_mariaj"] ?: "—")
                addRow("Kantite loto3", settingsMap["kantite_loto3"] ?: "—")
                addRow("Kantite loto4", settingsMap["kantite_loto4"] ?: "—")
                addRow("Kantite loto5", settingsMap["kantite_loto5"] ?: "—")
            } catch (e: Exception) {
                Toast.makeText(this@SettingsActivity, "Erè chaje paramèt yo: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun formatWithStatus(name: String?, status: String?): String {
        if (name.isNullOrEmpty()) return "—"
        return if (!status.isNullOrEmpty()) "$name - ($status)" else name
    }

    private fun addRow(label: String, value: String) {
        val rowBinding = ItemSettingsRowBinding.inflate(
            LayoutInflater.from(this), binding.llSettingsContainer, false
        )
        rowBinding.tvLabel.text = label
        rowBinding.tvValue.text = value
        binding.llSettingsContainer.addView(rowBinding.root)
    }

    private fun addSection(title: String) {
        val sectionBinding = ItemSettingsSectionBinding.inflate(
            LayoutInflater.from(this), binding.llSettingsContainer, false
        )
        (sectionBinding.root as TextView).text = title
        binding.llSettingsContainer.addView(sectionBinding.root)
    }
}