package com.plusgroup.pos.util

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.plusgroup.pos.network.ApiClient
import com.plusgroup.pos.network.models.Draw
import com.plusgroup.pos.network.models.LotteryGame
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Tiraj ouvè yo ak jwèt yo, sere nan memwa E sou aparèy la.
 *
 * "Nouvèl fich" montre yo TOUSWIT (pa tann rezo a), epi li rafrechi yo an
 * awyè plan. Akèy la prechaje yo chak fwa app la retounen devan.
 *
 * Siyal fèb (ajan an te soti nan app la lontan): lis jodi a pa efase apre
 * kèk minit ankò. Nou kenbe tiraj JODI A (dat Ayiti) ki poko fèmen dapre lè
 * a — menm si app la te fèmen nèt — epi rezo a eseye plizyè fwa an awyè plan.
 * Sèvè a toujou verifye tiraj la lè fich la vann (pa gen risk vann apre lè).
 */
object DataCache {

    private const val PREFS = "plus_draw_cache"
    private const val GAMES_MAX_AGE_MS = 24 * 60 * 60 * 1000L
    private val haiti: TimeZone = TimeZone.getTimeZone("America/Port-au-Prince")
    private val gson = Gson()
    private val lock = Mutex()

    @Volatile private var draws: List<Draw> = emptyList()
    @Volatile private var games: List<LotteryGame> = emptyList()
    @Volatile private var loadedAt = 0L
    @Volatile private var warmed = false

    private fun fmt(p: String, d: Date) = SimpleDateFormat(p, Locale.US).apply { timeZone = haiti }.format(d)

    /** Dènye fwa sèvè a te bay lis la (ms), 0 si janm. */
    fun loadedAt(): Long = loadedAt

    /** Chaje dènye lis ki te sere sou aparèy la (si memwa a vid, egz. app la te fèmen). */
    fun warm(context: Context) {
        if (warmed) return
        warmed = true
        if (draws.isNotEmpty()) return
        try {
            val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val d: List<Draw>? = p.getString("draws", null)?.let { gson.fromJson(it, object : TypeToken<List<Draw>>() {}.type) }
            val g: List<LotteryGame>? = p.getString("games", null)?.let { gson.fromJson(it, object : TypeToken<List<LotteryGame>>() {}.type) }
            if (!d.isNullOrEmpty()) draws = d
            if (!g.isNullOrEmpty()) games = g
            loadedAt = p.getLong("at", 0L)
        } catch (_: Exception) {
        }
    }

    /** Tiraj ki toujou ouvè: dat jodi a (lè Ayiti) epi lè fèmen an poko pase. */
    fun openDraws(): List<Draw> {
        val nowDate = ServerClock.now()
        val today = fmt("yyyy-MM-dd", nowDate)
        val yesterday = fmt("yyyy-MM-dd", Date(nowDate.time - 24 * 60 * 60 * 1000L))
        val now = fmt("HH:mm:ss", nowDate)
        return draws.filter { d ->
            val day = d.drawDate?.take(10)
            val close = d.closeTime
            val open = d.openTime
            val crossesMidnight = open != null && close != null && close < open
            when {
                // Tiraj ki travèse minwi (egz. 20:00 → 01:00): kite sèvè a deside
                crossesMidnight -> day == null || day == today || day == yesterday
                day != null && day != today -> false
                close == null -> true
                else -> now < close
            }
        }
    }

    fun games(): List<LotteryGame> =
        if (loadedAt == 0L || System.currentTimeMillis() - loadedAt > GAMES_MAX_AGE_MS) emptyList() else games

    fun put(newDraws: List<Draw>, newGames: List<LotteryGame>, context: Context? = null) {
        draws = newDraws
        if (newGames.isNotEmpty()) games = newGames
        loadedAt = System.currentTimeMillis()
        if (context != null) {
            try {
                context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString("draws", gson.toJson(draws))
                    .putString("games", gson.toJson(games))
                    .putLong("at", loadedAt)
                    .apply()
            } catch (_: Exception) {
            }
        }
    }

    /** Efase tout (egz. lè ajan an dekonekte oswa chanje bolèt). */
    fun clear(context: Context) {
        draws = emptyList(); games = emptyList(); loadedAt = 0L
        try { context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply() } catch (_: Exception) {}
    }

    /**
     * Chaje tiraj ouvè + jwèt yo (rele l an awyè plan).
     * Siyal fèb: eseye jiska [attempts] fwa (1.5 s, 4 s, 8 s ant yo). Tiraj yo ak
     * jwèt yo chaje separeman: si jwèt yo echwe, tiraj yo kanmenm rete.
     * Retounen true si lis tiraj la rive.
     */
    suspend fun refresh(context: Context, attempts: Int = 3): Boolean = lock.withLock {
        warm(context)
        val api = try { ApiClient.getService(context.applicationContext) } catch (_: Exception) { return@withLock false }
        val waits = longArrayOf(1_500L, 4_000L, 8_000L)
        for (i in 0 until attempts.coerceAtLeast(1)) {
            val d = try {
                val r = api.getDraws("open")
                if (r.isSuccessful) r.body()?.data else null
            } catch (_: Exception) {
                null
            }
            if (d != null) {
                val g = try { api.getGames().body()?.data } catch (_: Exception) { null }
                put(d, g ?: games, context)
                return@withLock true
            }
            if (i < attempts - 1) delay(waits[i.coerceAtMost(waits.size - 1)])
        }
        false
    }
}
