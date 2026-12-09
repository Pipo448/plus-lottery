package com.plusgroup.pos

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.plusgroup.pos.databinding.ActivityMainBinding
import com.plusgroup.pos.printer.PrinterManager
import com.plusgroup.pos.util.SessionManager

class MainActivity : BaseActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var printerManager: PrinterManager
    private lateinit var session: SessionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.btnBack.setOnClickListener { finish() }

        session = SessionManager(this)
        printerManager = PrinterManager(this)

        requestBluetoothPermissionsIfNeeded()
        setupPrinterUi()
        connectPrinter()

        binding.btnTestPrint.setOnClickListener {
            if (printerManager.isReady()) {
                printerManager.printTestReceipt()
            } else {
                Toast.makeText(this, com.plusgroup.pos.util.Lang.tr("Enprimant pa konekte toujou"), Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnChoosePrinter.setOnClickListener {
            showBluetoothPrinterPicker()
        }

        binding.btnLogout.setOnClickListener {
            session.clear()
            val loginIntent = Intent(this, LoginActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }
            startActivity(loginIntent)
            finish()
        }
    }

    private fun setupPrinterUi() {
        val isSunmi = printerManager.printerType == PrinterManager.PrinterType.SUNMI_INTEGRATED
        // Bouton an toujou vizib: sou kèk SUNMI (V2s, Android 11+) se "InnerPrinter" Bluetooth la ki mache
        binding.btnChoosePrinter.visibility = android.view.View.VISIBLE

        binding.tvPrinterStatus.text = if (isSunmi) {
            "Enprimant: SUNMI entegre — ap konekte..."
        } else if (printerManager.usingInnerService) {
            "Enprimant: entegre POS (Q2 / Q2i) — ap konekte..."
        } else {
            "Enprimant: Bluetooth eksitèn — ap konekte..."
        }
    }

    private fun connectPrinter() {
        printerManager.connect {
            runOnUiThread {
                val ready = printerManager.isReady()
                binding.btnChoosePrinter.visibility = android.view.View.VISIBLE
                binding.tvPrinterStatus.text = if (ready) {
                    if (printerManager.printerType == PrinterManager.PrinterType.SUNMI_INTEGRATED) "Enprimant: SUNMI entegre konekte ✅"
                    else "Enprimant: konekte ✅" + (if (printerManager.isSunmi) " (InnerPrinter)" else if (printerManager.usingInnerService) " (entegre POS)" else "")
                } else if (printerManager.printerType == PrinterManager.PrinterType.BLUETOOTH_EXTERNAL) {
                    "Enprimant: pa konekte.\n${printerManager.lastPrinterError ?: "chwazi youn pi ba a"}"
                } else {
                    "Enprimant: pa konekte — chwazi youn"
                }
            }
        }
    }

    private fun showBluetoothPrinterPicker() {
        val all = try { printerManager.getPairedBluetoothPrinters() } catch (_: SecurityException) {
            requestBluetoothPermissionsIfNeeded()
            emptyList()
        }
        // Enprimant entegre SUNMI a ("InnerPrinter") toujou an tèt lis la
        val inner = all.filter { it.address.equals(PrinterManager.SUNMI_INNER_MAC, true) || (it.name ?: "").contains("InnerPrinter", true) }
        val devices = inner + (all - inner.toSet())
        if (devices.isEmpty() && !printerManager.isSunmi && !printerManager.hasInnerService) {
            Toast.makeText(
                this,
                com.plusgroup.pos.util.Lang.tr("Pa gen aparèy Bluetooth pè. Al nan Paramèt > Bluetooth pou pè enprimant ou anvan."),
                Toast.LENGTH_LONG,
            ).show()
            return
        }

        val names = devices.map { d ->
            if (inner.contains(d)) "🖨️ Enprimant entegre SUNMI (${d.name ?: "InnerPrinter"})" else (d.name ?: d.address)
        }.toMutableList()
        // Sou yon SUNMI: opsyon pou retounen sou sèvis entegre a
        val withService = printerManager.isSunmi || printerManager.hasInnerService
        if (withService) names.add(if (printerManager.isSunmi) "⚙️ Sèvis SUNMI entegre (otomatik)" else "⚙️ Enprimant entegre POS la (Q2 / Q2i)")
        AlertDialog.Builder(this)
            .setTitle(com.plusgroup.pos.util.Lang.tr("Chwazi enprimant Bluetooth"))
            .setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, names)) { _, which ->
                if (withService && which == devices.size) {
                    printerManager.useSunmiService()
                    setupPrinterUi()
                    connectPrinter()
                    return@setAdapter
                }
                val selected = devices[which]
                Toast.makeText(this, "Ap konekte ak ${selected.name}...", Toast.LENGTH_SHORT).show()
                Thread {
                    val success = printerManager.selectBluetoothPrinter(selected)
                    runOnUiThread {
                        binding.tvPrinterStatus.text = if (success) {
                            "Enprimant: konekte ✅ (${selected.name})"
                        } else {
                            "Enprimant: echèk koneksyon.\n${printerManager.lastPrinterError ?: "pa gen detay"}"
                        }
                    }
                }.start()
            }
            .setNegativeButton(com.plusgroup.pos.util.Lang.tr("Anile"), null)
            .show()
    }

    private fun requestBluetoothPermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val permissions = arrayOf(
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN,
            )
            val notGranted = permissions.filter {
                ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
            }
            if (notGranted.isNotEmpty()) {
                ActivityCompat.requestPermissions(this, notGranted.toTypedArray(), 100)
            }
        }
    }

    override fun onDestroy() {
        printerManager.disconnect()
        super.onDestroy()
    }
}