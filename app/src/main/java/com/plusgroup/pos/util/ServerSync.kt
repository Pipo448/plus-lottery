package com.plusgroup.pos.util

import android.content.Context
import com.plusgroup.pos.network.ApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Mete lis SÈVÈ yo ajou an silans (lè aplikasyon an louvri, maks yon fwa chak 30 minit).
 *  • Eseye chak adrès santral (ServerConfig.CENTRAL_APIS) youn apre lòt.
 *  • Si sèvè ajan an itilize a chanje ADRÈS (menm kòd), POS la pase sou nouvo adrès la
 *    san dekonekte ajan an. Se konsa nou deplase sèvè a san mande pèsonn anyen.
 */
object ServerSync {
    private const val EVERY_MS = 30 * 60_000L
    @Volatile private var lastAt = 0L

    /** Lis la soti sou premye adrès santral ki reponn (null si okenn pa reponn) */
    suspend fun fetch(context: Context): List<ServerConfig.Server>? {
        val api = ApiClient.getService(context.applicationContext)
        for (central in ServerConfig.CENTRAL_APIS) {
            try {
                val res = api.getAppServers(central + "public/app-servers")
                if (!res.isSuccessful) continue
                val list = res.body()?.data.orEmpty().mapNotNull { s ->
                    val code = s.code?.trim().orEmpty()
                    val url = ServerConfig.normalizeApiUrl(s.apiUrl)
                    if (code.isEmpty() || url == null) null
                    else ServerConfig.Server(code, s.name?.takeIf { it.isNotBlank() } ?: code, url)
                }
                if (list.isNotEmpty()) return list
            } catch (_: Exception) { /* eseye pwochen adrès la */ }
        }
        return null
    }

    fun refresh(context: Context, scope: CoroutineScope) {
        val now = System.currentTimeMillis()
        if (now - lastAt < EVERY_MS) return
        lastAt = now
        val app = context.applicationContext
        scope.launch {
            val list = fetch(app) ?: return@launch
            ServerConfig.saveList(app, list)
            val cur = ServerConfig.current(app)
            val same = list.firstOrNull { it.code == cur.code } ?: return@launch
            if (ServerConfig.moveSilently(app, same)) ApiClient.reset()
        }
    }
}
