package com.plusgroup.pos.printer

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Parcel
import android.os.SystemClock
import android.util.Log

/**
 * Enprimant ENTEGRE POS "Q2 / Q2i" (JICAI), Senraise H10… ki pa SUNMI.
 *
 * Aparèy sa yo gen yon sèvis Android "recieptservice" (pakè `recieptservice.com.recieptservice`)
 * ki kontwole enprimant tèmik la. Nou konekte sou sèvis la epi nou voye l menm bit ESC/POS
 * nou voye bay yon enprimant Bluetooth (metòd `printEpson(byte[])`), konsa fich, rapò ak
 * tikè paryaj yo sanble egzakteman ak sa k soti sou lòt enprimant yo.
 *
 * Nou pa bezwen fichye AIDL: nou ekri apèl la nou menm (menm fòma ak kòd AIDL ki jenere a):
 *   deskriptè "recieptservice.com.recieptservice.PrinterInterface", tranzaksyon 1 = printEpson(byte[]).
 */
class ReceiptServicePrinter(context: Context) {

    private val ctx = context.applicationContext

    @Volatile private var binder: IBinder? = null
    @Volatile private var binding = false

    var lastError: String? = null
        private set

    val isBound: Boolean get() = binder?.isBinderAlive == true

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            binder = service
            binding = false
            lastError = null
            Log.i(TAG, "Sèvis enprimant entegre a konekte ($name)")
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            binder = null
            binding = false
        }

        override fun onBindingDied(name: ComponentName?) {
            binder = null
            binding = false
        }
    }

    /** Konekte sou sèvis la (li pa bloke). */
    fun bind(): Boolean {
        if (isBound || binding) return true
        val intent = Intent().setClassName(PKG, CLS)
        // Kèk vèsyon bezwen sèvis la demare anvan (sa ka refize sou Android 8+: se pa grav)
        try { ctx.startService(intent) } catch (_: Exception) { }
        return try {
            binding = ctx.bindService(intent, conn, Context.BIND_AUTO_CREATE)
            if (!binding) lastError = "Sèvis enprimant entegre a ($PKG) pa reponn."
            binding
        } catch (e: Exception) {
            lastError = "Sèvis enprimant entegre: ${e.javaClass.simpleName} — ${e.message}"
            binding = false
            false
        }
    }

    /** Tann sèvis la konekte (sou yon thread an fon sèlman). */
    fun awaitBound(timeoutMs: Long = 3000): Boolean {
        if (!isBound) bind()
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (!isBound && SystemClock.elapsedRealtime() < end) {
            try { Thread.sleep(50) } catch (_: InterruptedException) { break }
        }
        return isBound
    }

    /** Voye bit ESC/POS yo bay enprimant entegre a (an moso pou pa depase limit Binder la). */
    fun send(bytes: ByteArray): Boolean {
        if (!isBound && !awaitBound()) {
            if (lastError == null) lastError = "Sèvis enprimant entegre a pa konekte."
            return false
        }
        val b = binder ?: return false
        var off = 0
        while (off < bytes.size) {
            val end = minOf(bytes.size, off + CHUNK)
            val part = bytes.copyOfRange(off, end)
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR)
                data.writeByteArray(part)
                b.transact(TX_PRINT_EPSON, data, reply, 0)
                reply.readException()
            } catch (e: Exception) {
                Log.e(TAG, "Echèk enpresyon sou enprimant entegre a", e)
                lastError = "Enprimant entegre: ${e.javaClass.simpleName} — ${e.message}"
                binder = null
                return false
            } finally {
                reply.recycle()
                data.recycle()
            }
            off = end
            // Ti poz pou sèvis la gen tan pase done yo bay tèt enpresyon an
            if (off < bytes.size) try { Thread.sleep(20) } catch (_: InterruptedException) { }
        }
        lastError = null
        return true
    }

    fun unbind() {
        try { ctx.unbindService(conn) } catch (_: Exception) { }
        binder = null
        binding = false
    }

    companion object {
        private const val TAG = "ReceiptServicePrinter"
        const val PKG = "recieptservice.com.recieptservice"
        const val CLS = "recieptservice.com.recieptservice.service.PrinterService"
        private const val DESCRIPTOR = "recieptservice.com.recieptservice.PrinterInterface"
        private const val TX_PRINT_EPSON = IBinder.FIRST_CALL_TRANSACTION + 0
        private const val CHUNK = 4 * 1024

        /** Aparèy la gen sèvis enprimant entegre "recieptservice" la (Q2 / Q2i, Senraise…)? */
        fun isInstalled(context: Context): Boolean = try {
            context.packageManager.getPackageInfo(PKG, 0)
            true
        } catch (_: Exception) {
            false
        }
    }
}
