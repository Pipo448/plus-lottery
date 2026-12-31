package com.plusgroup.pos.ui

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.SystemClock
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.gson.JsonObject
import com.plusgroup.pos.network.ApiClient
import com.plusgroup.pos.util.ApiErrors
import com.plusgroup.pos.util.Lang
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * KADO FÈT FEN ANE (sql/093) sou POS la.
 *  - GET  agent/holiday      → kanpay la + kado ajan an si l louvri l deja
 *  - POST agent/holiday/open → sèvè a chwazi prim nan YON SÈL FWA epi sove l
 * Ekran an: fedatifis, "2027", yon bwat kado ki zoome, tout prim ki disponib yo.
 * Lè ajan an peze bwat la: NatCash (3 pi gwo vandè), minit Natcom, yon ti bizou,
 * oswa mesaj seryozite (bolèt la te deja bloke l). Tout animasyon an fèt sou
 * machin nan: sèvè a jis reponn 2 ti rechèch.
 */
object HolidayGift {
    private const val PREFS = "plus_holiday"
    private const val FAB_TAG = "plus_holiday_fab"
    private const val WA = "50941314961"

    private val NIGHT = Color.parseColor("#07143D")
    private val NAVY = Color.parseColor("#1A2F86")
    private val RED = Color.parseColor("#D80F22")
    private val GOLD = Color.parseColor("#F2B632")
    private val GOLD_SOFT = Color.parseColor("#FFE39A")
    private val CREAM = Color.parseColor("#FFF7E3")

    private var dialog: Dialog? = null

    /** Rele nan onResume Dashboard la. */
    suspend fun check(activity: AppCompatActivity) {
        val data = try {
            val res = ApiClient.getService(activity.applicationContext).holidayState()
            if (res.isSuccessful) res.body()?.get("data")?.takeIf { it.isJsonObject }?.asJsonObject else null
        } catch (_: Exception) { null }
        if (activity.isFinishing) return
        val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val old = root.findViewWithTag<View>(FAB_TAG)
        if (data == null || !bool(data, "visible")) {
            if (old != null) root.removeView(old)
            return
        }
        if (old == null) addFab(activity, root, data) else old.setOnClickListener { show(activity, data) }

        val gift = data.get("gift")?.takeIf { it.isJsonObject }
        if (gift == null) {
            // Poko louvri: montre l poukont li yon fwa pa jou
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            val prefs = activity.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (prefs.getString("shown", "") != today) {
                prefs.edit().putString("shown", today).apply()
                show(activity, data)
            }
        }
    }

    // ------------------------------------------------------------ Bouton 🎁
    private fun addFab(activity: AppCompatActivity, root: ViewGroup, data: JsonObject) {
        val size = dp(activity, 56f)
        val fab = TextView(activity).apply {
            tag = FAB_TAG
            text = "🎁"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            gravity = Gravity.CENTER
            contentDescription = Lang.tr("Kado fèt ou")
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(RED); setStroke(dp(activity, 2f), GOLD) }
            if (android.os.Build.VERSION.SDK_INT >= 21) elevation = dp(activity, 8f).toFloat()
            setOnClickListener { show(activity, data) }
        }
        val lp = FrameLayout.LayoutParams(size, size, Gravity.BOTTOM or Gravity.END).apply {
            val m = dp(activity, 16f); setMargins(m, m, m, m)
        }
        root.addView(fab, lp)
        ObjectAnimator.ofFloat(fab, "rotation", 0f, -12f, 12f, -6f, 0f).apply {
            duration = 900; startDelay = 1200; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.RESTART
            start()
        }
    }

    // ------------------------------------------------------------ Ekran an
    private fun show(activity: AppCompatActivity, data: JsonObject) {
        if (activity.isFinishing || dialog?.isShowing == true) return
        val ctx: Context = activity
        val d = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)

        val frame = FrameLayout(ctx).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(NAVY, NIGHT, Color.parseColor("#03091E")))
        }
        val fireworks = FireworksView(ctx)
        frame.addView(fireworks, FrameLayout.LayoutParams(-1, -1))

        val scroll = ScrollView(ctx).apply { isFillViewport = true }
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val p = dp(ctx, 20f); setPadding(p, dp(ctx, 40f), p, p)
        }
        scroll.addView(col, FrameLayout.LayoutParams(-1, -2))
        frame.addView(scroll, FrameLayout.LayoutParams(-1, -1))

        val close = TextView(ctx).apply {
            text = "×"
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f); gravity = Gravity.CENTER
            contentDescription = Lang.tr("Fèmen")
            background = round(Color.argb(30, 255, 255, 255), dp(ctx, 12f).toFloat())
            setOnClickListener { d.dismiss() }
        }
        frame.addView(close, FrameLayout.LayoutParams(dp(ctx, 46f), dp(ctx, 46f), Gravity.TOP or Gravity.END).apply {
            val m = dp(ctx, 12f); setMargins(m, m, m, m)
        })

        col.addView(tv(ctx, "PLUS GROUP · Plus Lotterie", 14f, GOLD_SOFT, bold = true))
        col.addView(tv(ctx, Lang.tr("Jwaye Nwèl & bòn ane"), 24f, Color.WHITE, bold = true).apply { setPadding(0, dp(ctx, 6f), 0, 0) })
        col.addView(tv(ctx, "2027", 64f, GOLD, bold = true).apply {
            setTypeface(Typeface.DEFAULT_BOLD, Typeface.BOLD_ITALIC)
            setShadowLayer(2f, 0f, dp(ctx, 4f).toFloat(), Color.argb(90, 0, 0, 0))
        })

        val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        col.addView(body, LinearLayout.LayoutParams(-1, -2))

        val existing = data.get("gift")?.takeIf { it.isJsonObject }?.asJsonObject
        if (existing != null) showReveal(activity, body, existing, d)
        else buildBox(activity, body, data, d, fireworks)

        d.setContentView(frame)
        // Klavye a pa kouvri fòm gayan an
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        d.setOnDismissListener { fireworks.stop(); if (dialog === d) dialog = null }
        dialog = d
        d.show()
        fireworks.start(6500L)
    }

    private fun buildBox(activity: AppCompatActivity, body: LinearLayout, data: JsonObject, d: Dialog, fireworks: FireworksView) {
        val ctx: Context = activity
        val canOpen = bool(data, "canOpen")
        val opensDay = dayLabel(str(data, "opensAt"))

        body.addView(tv(ctx, Lang.tr("Mèsi pou travay ou ane sa a! Gen yon kado k ap tann ou. Chak ajan jwenn sa l merite."), 15f,
            Color.argb(215, 255, 247, 227)).apply { setPadding(0, dp(ctx, 8f), 0, dp(ctx, 8f)); setLineSpacing(0f, 1.2f) })

        val box = GiftBoxView(ctx)
        val boxSize = dp(ctx, 170f)
        body.addView(box, LinearLayout.LayoutParams(boxSize, boxSize).apply { topMargin = dp(ctx, 6f) })
        box.scaleX = 0.15f; box.scaleY = 0.15f; box.alpha = 0f; box.rotation = -12f
        box.animate().scaleX(1f).scaleY(1f).alpha(1f).rotation(0f).setDuration(900).setInterpolator(OvershootInterpolator(1.6f)).start()
        val wobble = ObjectAnimator.ofFloat(box, "rotation", 0f, 0f, 0f, -5f, 5f, -3f, 0f).apply {
            duration = 2600; startDelay = 1200; repeatCount = ValueAnimator.INFINITE
            start()
        }

        val hint = tv(ctx, if (canOpen) Lang.tr("Peze bwat la pou louvri l")
            else Lang.tr("Bwat kado a ap louvri {d}.").replace("{d}", opensDay), 15f, GOLD_SOFT, bold = true)
        hint.setPadding(0, dp(ctx, 10f), 0, dp(ctx, 4f))
        body.addView(hint)

        // 100 000 goud pou tout vandè yo (bann lò)
        val pool = tv(ctx, Lang.tr("Plis pase 100 000 goud ap distribiye bay tout vandè ki ap travay sou sistèm Plus Lotterie a atravè tout peyi a."), 14f, NIGHT, bold = true).apply {
            val p = dp(ctx, 12f); setPadding(p, dp(ctx, 10f), p, dp(ctx, 10f)); setLineSpacing(0f, 1.2f)
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(GOLD_SOFT, GOLD)).apply { cornerRadius = dp(ctx, 14f).toFloat() }
        }
        body.addView(pool, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(ctx, 14f) })
        val prizes = prizeRow(ctx)
        body.addView(prizes, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(ctx, 10f) })

        var busy = false
        box.contentDescription = Lang.tr("Louvri kado a")
        box.setOnClickListener {
            if (!canOpen || busy) return@setOnClickListener
            busy = true
            wobble.cancel()
            box.rotation = 0f
            hint.text = Lang.tr("Ap louvri...")
            ObjectAnimator.ofFloat(box, "translationX", 0f, -18f, 18f, -12f, 12f, -6f, 0f).apply { duration = 600; start() }
            activity.lifecycleScope.launch {
                val started = SystemClock.uptimeMillis()
                val res = try { ApiClient.getService(ctx.applicationContext).holidayOpen(JsonObject()) } catch (_: Exception) { null }
                val wait = 900 - (SystemClock.uptimeMillis() - started)
                if (wait > 0) delay(wait)
                if (!d.isShowing) return@launch
                val gift = res?.takeIf { it.isSuccessful }?.body()?.get("data")?.takeIf { it.isJsonObject }?.asJsonObject
                    ?.get("gift")?.takeIf { it.isJsonObject }?.asJsonObject
                if (gift == null) {
                    busy = false
                    hint.text = if (res != null && !res.isSuccessful) ApiErrors.message(res, Lang.tr("Pa ka louvri kado a kounye a. Eseye ankò."))
                        else Lang.tr("Pa ka louvri kado a kounye a. Eseye ankò.")
                    wobble.start()
                    return@launch
                }
                data.add("gift", gift)
                box.animate().scaleX(1.25f).scaleY(1.25f).alpha(0f).setDuration(350).withEndAction {
                    body.removeAllViews()
                    showReveal(activity, body, gift, d)
                    fireworks.start(4500L, 1.4f)
                }.start()
            }
        }
    }

    private fun prizeRow(ctx: Context): LinearLayout {
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        fun cell(ico: String, title: String, sub: String) = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            val p = dp(ctx, 8f); setPadding(p / 2, p + 2, p / 2, p + 2)
            background = round(Color.argb(20, 255, 255, 255), dp(ctx, 14f).toFloat(), Color.argb(34, 255, 255, 255))
            addView(tv(ctx, ico, 24f, Color.WHITE))
            addView(tv(ctx, title, 13f, Color.WHITE, bold = true).apply { setPadding(0, dp(ctx, 4f), 0, 0) })
            addView(tv(ctx, sub, 11f, Color.argb(170, 255, 247, 227)).apply { setPadding(0, dp(ctx, 2f), 0, 0) })
        }
        val cells = listOf(
            cell("💵", Lang.tr("Lajan NatCash"), Lang.tr("3 pi gwo vandè yo")),
            cell("📱", Lang.tr("Minit Natcom"), Lang.tr("10 gayan o aza")),
            cell("💋", Lang.tr("Yon ti bizou"), Lang.tr("Pou tout ajan")),
        )
        cells.forEachIndexed { i, c ->
            row.addView(c, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) leftMargin = dp(ctx, 8f) })
        }
        return row
    }

    private fun showReveal(activity: AppCompatActivity, body: LinearLayout, gift: JsonObject, d: Dialog) {
        val ctx: Context = activity
        val prize = str(gift, "prize")
        val warn = prize == "warning"
        val winner = prize == "cash" || prize == "minutes"

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            val p = dp(ctx, 18f); setPadding(p, p, p, p)
            background = if (warn) round(Color.parseColor("#FFF3E0"), dp(ctx, 20f).toFloat(), Color.parseColor("#F59E0B"), dp(ctx, 2f))
                else round(CREAM, dp(ctx, 20f).toFloat())
        }
        body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(ctx, 18f) })

        val dark = NIGHT
        fun title(s: String) = tv(ctx, s, 20f, dark, bold = true).apply { setPadding(0, dp(ctx, 6f), 0, 0) }

        when (prize) {
            "cash" -> {
                card.addView(tv(ctx, "🏆", 48f, dark))
                card.addView(title(Lang.tr("Felisitasyon! Ou se youn pami gayan ki ap benefisye nan 100 000 goud Plus Lotterie ap bay la.")))
            }
            "minutes" -> {
                card.addView(tv(ctx, "📱", 48f, dark))
                card.addView(title(Lang.tr("Bravo! Ou genyen minit Natcom.")))
            }
            "warning" -> {
                card.addView(tv(ctx, "📋", 48f, dark))
                card.addView(title(Lang.tr("Bòn ane 2027!")))
                card.addView(para(ctx, Lang.tr("Mete seryozite nan kontwòl rapò w ap remèt la."), bold = true))
                card.addView(para(ctx, Lang.tr("Yon rapò klè ak kòb kòrèk chak jou se sa ki bati konfyans ak bolèt ou a. Nou konte sou ou pou 2027.")))
            }
            else -> {
                val kiss = tv(ctx, "💋", 52f, dark)
                card.addView(kiss)
                ObjectAnimator.ofFloat(kiss, "scaleX", 1f, 1.25f, 0.95f, 1f).apply { duration = 1400; repeatCount = ValueAnimator.INFINITE; start() }
                ObjectAnimator.ofFloat(kiss, "scaleY", 1f, 1.25f, 0.95f, 1f).apply { duration = 1400; repeatCount = ValueAnimator.INFINITE; start() }
                card.addView(title(Lang.tr("Yon ti bizou pou ou!")))
                card.addView(para(ctx, Lang.tr("PLUS GROUP swete w yon bèl fèt ak yon ane 2027 plen lapè, lasante ak bon vant. Mèsi pou travay ou ane sa a!")))
            }
        }

        // Gayan: fòm nimewo NatCash/Natcom + non konplè (oswa "deja resevwa")
        if (winner) {
            val claim = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            card.addView(claim, LinearLayout.LayoutParams(-1, -2))
            renderClaim(activity, claim, gift, editing = str(gift, "claimedAt").isEmpty())
        }

        // ID kado a (pou screenshot)
        val code = str(gift, "code")
        if (code.isNotEmpty()) {
            val idBox = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                val p = dp(ctx, 10f); setPadding(p, p, p, p)
                background = round(Color.argb(10, 7, 20, 61), dp(ctx, 12f).toFloat(), Color.argb(80, 7, 20, 61), dp(ctx, 1f))
            }
            idBox.addView(tv(ctx, Lang.tr("ID kado:") + " " + code, 17f, dark, bold = true))
            idBox.addView(tv(ctx, Lang.tr("Fè yon screenshot ekran sa a epi kenbe ID sa a."), 12f, Color.argb(160, 7, 20, 61)).apply { setPadding(0, dp(ctx, 2f), 0, 0) })
            card.addView(idBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(ctx, 14f) })
        }

        val actions = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        card.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(ctx, 16f) })
        if (winner && !bool(gift, "paid")) {
            val msg = Lang.tr("Bonjou PLUS GROUP, mwen genyen kado fèt la. ID: {c}").replace("{c}", code)
            actions.addView(button(ctx, "WhatsApp", Color.parseColor("#1FA855"), Color.WHITE) {
                try {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$WA?text=" + Uri.encode(msg))))
                } catch (_: Exception) {}
            }, LinearLayout.LayoutParams(-2, dp(ctx, 46f)).apply { rightMargin = dp(ctx, 10f) })
        }
        val closeLabel = when (prize) { "warning" -> Lang.tr("Mwen konprann"); "bizou" -> Lang.tr("Mèsi!"); else -> Lang.tr("Fèmen") }
        actions.addView(button(ctx, closeLabel, Color.argb(22, 7, 20, 61), dark) { d.dismiss() }, LinearLayout.LayoutParams(-2, dp(ctx, 46f)))

        card.scaleX = 0.6f; card.scaleY = 0.6f; card.alpha = 0f
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(600).setInterpolator(OvershootInterpolator(1.5f)).start()
    }

    private fun para(ctx: Context, s: String, bold: Boolean = false) =
        tv(ctx, s, 15f, if (bold) NIGHT else Color.argb(200, 7, 20, 61), bold = bold).apply {
            setPadding(0, dp(ctx, 8f), 0, 0); setLineSpacing(0f, 1.2f)
        }

    /** Fòm gayan an. `gift` modifye sou plas pou bouton 🎁 a montre menm bagay la apre. */
    private fun renderClaim(activity: AppCompatActivity, box: LinearLayout, gift: JsonObject, editing: Boolean) {
        val ctx: Context = activity
        val cash = str(gift, "prize") == "cash"
        box.removeAllViews()
        if (bool(gift, "paid")) {
            box.addView(tv(ctx, Lang.tr("✅ Ou te deja resevwa kado sa a. Mèsi!"), 15f, Color.parseColor("#0D7A3F"), bold = true).apply { setPadding(0, dp(ctx, 10f), 0, 0) })
            return
        }
        if (!editing) {
            box.addView(para(ctx, Lang.tr("✓ Nou resevwa enfòmasyon w yo. PLUS GROUP ap voye kado a ba ou.")))
            box.addView(para(ctx, str(gift, "claimName") + " · " + str(gift, "claimPhone"), bold = true))
            box.addView(tv(ctx, Lang.tr("Korije enfòmasyon yo"), 14f, RED, bold = true).apply {
                setPadding(0, dp(ctx, 8f), 0, dp(ctx, 4f))
                setOnClickListener { renderClaim(activity, box, gift, editing = true) }
            })
            return
        }
        box.addView(para(ctx, if (cash) Lang.tr("Mete nimewo NatCash ou ak non konplè w pou nou ka voye kado a ba ou.")
            else Lang.tr("Mete nimewo Natcom ou ak non konplè w pou nou ka voye minit yo ba ou.")))
        fun label(s: String) = tv(ctx, s, 13f, NIGHT, bold = true).apply { gravity = Gravity.START; setPadding(dp(ctx, 2f), dp(ctx, 10f), 0, dp(ctx, 4f)) }
        fun field(hint: String, type: Int, value: String) = EditText(ctx).apply {
            this.hint = hint
            inputType = type
            setText(value)
            setSingleLine(true)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(NIGHT)
            val p = dp(ctx, 12f); setPadding(p, 0, p, 0)
            background = round(Color.WHITE, dp(ctx, 12f).toFloat(), Color.argb(60, 7, 20, 61), dp(ctx, 2f))
        }
        val phone = field("4131 4961", InputType.TYPE_CLASS_PHONE, str(gift, "claimPhone"))
        val name = field(Lang.tr("Non ak siyati"), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_VARIATION_PERSON_NAME, str(gift, "claimName"))
        box.addView(label(if (cash) Lang.tr("Nimewo NatCash") else Lang.tr("Nimewo Natcom")), LinearLayout.LayoutParams(-1, -2))
        box.addView(phone, LinearLayout.LayoutParams(-1, dp(ctx, 48f)))
        box.addView(label(Lang.tr("Non konplè")), LinearLayout.LayoutParams(-1, -2))
        box.addView(name, LinearLayout.LayoutParams(-1, dp(ctx, 48f)))
        val err = tv(ctx, "", 13f, Color.parseColor("#B42318"), bold = true).apply { setPadding(0, dp(ctx, 6f), 0, 0) }
        box.addView(err)
        var busy = false
        lateinit var send: TextView
        send = button(ctx, Lang.tr("Voye"), GOLD, NIGHT) {
            if (busy) return@button
            busy = true; err.text = ""; send.text = Lang.tr("Ap voye...")
            val payload = JsonObject().apply {
                addProperty("phone", phone.text.toString())
                addProperty("fullName", name.text.toString())
            }
            activity.lifecycleScope.launch {
                val res = try { ApiClient.getService(ctx.applicationContext).holidayClaim(payload) } catch (_: Exception) { null }
                busy = false; send.text = Lang.tr("Voye")
                val g = res?.takeIf { it.isSuccessful }?.body()?.get("data")?.takeIf { it.isJsonObject }?.asJsonObject
                    ?.get("gift")?.takeIf { it.isJsonObject }?.asJsonObject
                if (g == null) {
                    err.text = if (res != null) ApiErrors.message(res, Lang.tr("Pa ka voye enfòmasyon yo. Eseye ankò."))
                        else Lang.tr("Pa ka voye enfòmasyon yo. Eseye ankò.")
                    return@launch
                }
                for ((k, v) in g.entrySet()) gift.add(k, v)
                renderClaim(activity, box, gift, editing = false)
            }
        }
        box.addView(send, LinearLayout.LayoutParams(-1, dp(ctx, 48f)).apply { topMargin = dp(ctx, 10f) })
    }

    // ------------------------------------------------------------ Ti zouti
    private fun tv(ctx: Context, s: String, sp: Float, color: Int, bold: Boolean = false) = TextView(ctx).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        gravity = Gravity.CENTER
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun button(ctx: Context, label: String, bg: Int, fg: Int, onClick: () -> Unit): TextView = TextView(ctx).apply {
        text = label
        setTextColor(fg)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        val p = dp(ctx, 18f); setPadding(p, 0, p, 0)
        background = round(bg, dp(ctx, 14f).toFloat())
        setOnClickListener { onClick() }
    }

    private fun round(color: Int, radius: Float, stroke: Int? = null, strokeW: Int = 1) = GradientDrawable().apply {
        setColor(color); cornerRadius = radius
        if (stroke != null) setStroke(strokeW, stroke)
    }

    private fun dp(ctx: Context, v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics).toInt()

    private fun bool(o: JsonObject, k: String): Boolean =
        try { o.get(k)?.takeIf { !it.isJsonNull }?.asBoolean ?: false } catch (_: Exception) { false }

    private fun str(o: JsonObject, k: String): String =
        try { o.get(k)?.takeIf { !it.isJsonNull }?.asString ?: "" } catch (_: Exception) { "" }

    private fun num(o: JsonObject, k: String): Double =
        try { o.get(k)?.takeIf { !it.isJsonNull }?.asDouble ?: 0.0 } catch (_: Exception) { 0.0 }

    /** "2027-01-01T05:00:00.000Z" → "1 janvye" (lè Ayiti) */
    private fun dayLabel(iso: String): String {
        if (iso.isBlank()) return ""
        // "…T05:00:00.000Z" / "…T05:00:00+00:00" → "…T05:00:00+0000" (fòma 'Z' ki mache sou tout Android)
        val clean = iso.replace(Regex("\\.\\d+"), "").replace("Z", "+0000")
            .replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2")
        val date = try { SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).parse(clean) } catch (_: Exception) { null }
            ?: return iso.take(10)
        val months = if (Lang.tr("Fèmen") == "Fermer")
            listOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre")
        else listOf("janvye", "fevriye", "mas", "avril", "me", "jen", "jiyè", "out", "septanm", "oktòb", "novanm", "desanm")
        val cal = java.util.Calendar.getInstance(TimeZone.getTimeZone("America/Port-au-Prince")).apply { time = date }
        val time = String.format(Locale.US, "%02d:%02d", cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE))
        return "${cal.get(java.util.Calendar.DAY_OF_MONTH)} ${months[cal.get(java.util.Calendar.MONTH)]} $time"
    }

    // ------------------------------------------------------------ Fedatifis
    private class FireworksView(ctx: Context) : View(ctx) {
        private class Rocket(var x: Float, var y: Float, var vx: Float, var vy: Float, val target: Float, val color: Int)
        private class Spark(var x: Float, var y: Float, var vx: Float, var vy: Float, var life: Float, val decay: Float, val color: Int)

        private val colors = intArrayOf(
            Color.parseColor("#F2B632"), Color.parseColor("#FFD76A"), Color.parseColor("#FF3B4E"),
            Color.WHITE, Color.parseColor("#5FB8FF"), Color.parseColor("#7EE2A8"),
        )
        private val rockets = ArrayList<Rocket>()
        private val sparks = ArrayList<Spark>()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val density = ctx.resources.displayMetrics.density
        private var endAt = 0L
        private var lastLaunch = 0L
        private var gap = 520L
        private var running = false

        fun start(durationMs: Long, intensity: Float = 1f) {
            endAt = SystemClock.uptimeMillis() + durationMs
            gap = (520L / intensity.coerceAtLeast(0.3f)).toLong()
            if (!running) { running = true; postInvalidateOnAnimation() }
        }

        fun stop() { running = false; rockets.clear(); sparks.clear() }

        private fun launch() {
            val w = width.toFloat(); val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            rockets.add(Rocket(
                x = w * (0.15f + Random.nextFloat() * 0.7f), y = h + 10f,
                vx = (Random.nextFloat() - 0.5f) * 1.2f * density,
                vy = -(h * 0.011f + Random.nextFloat() * h * 0.004f),
                target = h * (0.12f + Random.nextFloat() * 0.33f),
                color = colors[Random.nextInt(colors.size)],
            ))
        }

        private fun explode(r: Rocket) {
            val n = 48
            val ring = Random.nextFloat() < 0.35f
            for (i in 0 until n) {
                val a = (Math.PI * 2 * i / n).toFloat() + Random.nextFloat() * 0.1f
                val s = (if (ring) 3.2f else 1f + Random.nextFloat() * 3.4f) * density * 0.8f
                sparks.add(Spark(r.x, r.y, cos(a) * s, sin(a) * s, 1f, 0.011f + Random.nextFloat() * 0.012f,
                    if (Random.nextFloat() < 0.2f) Color.WHITE else r.color))
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (!running) return
            val now = SystemClock.uptimeMillis()
            if (now < endAt && now - lastLaunch > gap) { launch(); lastLaunch = now }
            val dot = 2f * density

            val ri = rockets.iterator()
            while (ri.hasNext()) {
                val r = ri.next()
                r.x += r.vx; r.y += r.vy; r.vy *= 0.985f
                paint.color = r.color; paint.alpha = 255
                canvas.drawCircle(r.x, r.y, dot, paint)
                if (r.y <= r.target || r.vy > -1f) { explode(r); ri.remove() }
            }
            val si = sparks.iterator()
            while (si.hasNext()) {
                val s = si.next()
                s.x += s.vx; s.y += s.vy
                s.vx *= 0.97f; s.vy = s.vy * 0.97f + 0.045f * density
                s.life -= s.decay
                if (s.life <= 0f) { si.remove(); continue }
                paint.color = s.color
                paint.alpha = (s.life * 255).toInt().coerceIn(0, 255)
                canvas.drawCircle(s.x, s.y, dot * 0.9f, paint)
            }
            if (now < endAt || rockets.isNotEmpty() || sparks.isNotEmpty()) postInvalidateOnAnimation()
            else running = false
        }
    }

    // ------------------------------------------------------------ Bwat kado
    private class GiftBoxView(ctx: Context) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = HolidayGift.GOLD }
        private val rect = RectF()

        init { isClickable = true; isFocusable = true }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat(); val h = height.toFloat()
            val r = w * 0.04f
            // glow anba bwat la
            paint.shader = null
            paint.color = Color.argb(70, 242, 182, 50)
            canvas.drawOval(RectF(w * 0.08f, h * 0.78f, w * 0.92f, h * 0.98f), paint)

            // baz la
            rect.set(w * 0.12f, h * 0.40f, w * 0.88f, h * 0.92f)
            paint.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, Color.parseColor("#FF3B4E"), Color.parseColor("#9C0716"), Shader.TileMode.CLAMP)
            canvas.drawRoundRect(rect, r, r, paint)
            // riban vètikal
            paint.shader = LinearGradient(w * 0.43f, 0f, w * 0.57f, 0f, intArrayOf(HolidayGift.GOLD, HolidayGift.GOLD_SOFT, HolidayGift.GOLD), null, Shader.TileMode.CLAMP)
            canvas.drawRect(w * 0.43f, h * 0.40f, w * 0.57f, h * 0.92f, paint)

            // kouvèti a
            rect.set(w * 0.06f, h * 0.28f, w * 0.94f, h * 0.42f)
            paint.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, Color.parseColor("#FF4F60"), Color.parseColor("#C00B1D"), Shader.TileMode.CLAMP)
            canvas.drawRoundRect(rect, r, r, paint)
            paint.shader = LinearGradient(w * 0.42f, 0f, w * 0.58f, 0f, intArrayOf(HolidayGift.GOLD, HolidayGift.GOLD_SOFT, HolidayGift.GOLD), null, Shader.TileMode.CLAMP)
            canvas.drawRect(w * 0.42f, h * 0.28f, w * 0.58f, h * 0.42f, paint)
            paint.shader = null

            // ne a (2 bouk)
            stroke.strokeWidth = w * 0.035f
            canvas.save(); canvas.rotate(-24f, w * 0.38f, h * 0.20f)
            canvas.drawOval(RectF(w * 0.22f, h * 0.12f, w * 0.50f, h * 0.28f), stroke); canvas.restore()
            canvas.save(); canvas.rotate(24f, w * 0.62f, h * 0.20f)
            canvas.drawOval(RectF(w * 0.50f, h * 0.12f, w * 0.78f, h * 0.28f), stroke); canvas.restore()
        }
    }
}
