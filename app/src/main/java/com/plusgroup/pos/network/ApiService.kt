package com.plusgroup.pos.network

import com.plusgroup.pos.network.models.AgentBalance
import com.plusgroup.pos.network.models.AgentPrime
import com.plusgroup.pos.network.models.AgentProfile
import com.plusgroup.pos.network.models.ApiDataResponse
import com.plusgroup.pos.network.models.ApiListResponse
import com.plusgroup.pos.network.models.ApiMessageResponse
import com.plusgroup.pos.network.models.BlockedNumber
import com.plusgroup.pos.network.models.CompanySetting
import com.plusgroup.pos.network.models.Draw
import com.plusgroup.pos.network.models.EliminatedReport
import com.plusgroup.pos.network.models.FinTirageReport
import com.plusgroup.pos.network.models.GagnantReport
import com.plusgroup.pos.network.models.TransactionLine
import com.plusgroup.pos.network.models.FicheSummary
import com.plusgroup.pos.network.models.FreeMariageInfo
import com.plusgroup.pos.network.models.LotteryGame
import com.plusgroup.pos.network.models.LoginRequest
import com.plusgroup.pos.network.models.LoginResponse
import com.plusgroup.pos.network.models.PartialReport
import com.plusgroup.pos.network.models.RegisterDeviceRequest
import com.plusgroup.pos.network.models.SellFicheRequest
import com.plusgroup.pos.network.models.SellFicheResponse
import com.plusgroup.pos.network.models.SellTicketRequest
import com.plusgroup.pos.network.models.SellTicketResponse
import com.plusgroup.pos.network.models.Ticket
import com.plusgroup.pos.network.models.VerifyTicketResult
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface ApiService {

    @POST("auth/login")
    suspend fun login(@Body body: LoginRequest): Response<LoginResponse>

    // ----- Anvan login (piblik) — menm pwosesis ak "LOAD SERVEUR" SGL -----
    /** Lis SÈVÈ yo: toujou sou sèvè santral la (URL konplè) */
    @GET
    suspend fun getAppServers(@retrofit2.http.Url url: String): Response<ApiListResponse<com.plusgroup.pos.network.models.AppServer>>

    /** DEVICE ID sa a se pou ki bolèt sou sèvè a (non + logo) */
    @GET("public/device/{code}")
    suspend fun lookupDevice(@retrofit2.http.Path("code") code: String): Response<ApiDataResponse<com.plusgroup.pos.network.models.DeviceInfo>>

    @POST("agent/register-device")
    suspend fun registerDevice(@Body body: RegisterDeviceRequest): Response<ApiMessageResponse>

    @GET("agent/profile")
    suspend fun getProfile(): Response<ApiDataResponse<AgentProfile>>

    // Vèsyon esè 7 jou (sql/023): konbyen tan ki rete pou bolèt la
    @GET("tenant/trial-status")
    suspend fun getTrialStatus(): Response<ApiDataResponse<com.plusgroup.pos.network.models.TrialStatus>>

    @GET("agent/balance")
    suspend fun getBalance(): Response<ApiDataResponse<AgentBalance>>

    @GET("agent/draws")
    suspend fun getDraws(@Query("status") status: String = "open"): Response<ApiListResponse<Draw>>

    @GET("agent/games")
    suspend fun getGames(): Response<ApiListResponse<LotteryGame>>

    // Vann TOUT yon fich nan yon sèl demann (atomik). Itilize sa pou tout vant.
    @POST("agent/fiches")
    suspend fun sellFiche(@Body body: SellFicheRequest): Response<SellFicheResponse>

    // Ansyen fason (yon boul pa demann) — kenbe pou konpatibilite sèlman.
    @POST("agent/tickets")
    suspend fun sellTicket(@Body body: SellTicketRequest): Response<SellTicketResponse>

    // "Chache Fich" — chèche yon tikè pa nimewo (via SCAN oswa antre manyèl)
    @GET("agent/tickets/verify/{ticketNumber}")
    suspend fun verifyTicket(@Path("ticketNumber") ticketNumber: String): Response<ApiDataResponse<VerifyTicketResult>>

    // "Fich Mwen Yo" — kounye a retounen YON REZIME PA FICH (gwoupe pa
    // fiche_number backend a fè), pa yon liy pa boul.
    @GET("agent/tickets")
    suspend fun getMyTickets(
        @Query("start") start: String? = null,
        @Query("end") end: String? = null,
    ): Response<ApiListResponse<FicheSummary>>

    // Detay yon sèl tikè pa ID (rete itil pou lòt kontèks, egzanp verifikasyon)
    // PEYE yon fich ki genyen (tout liy ki genyen yo)
    @PATCH("agent/tickets/fiche/{ficheNumber}/pay")
    suspend fun payFiche(@Path("ficheNumber") ficheNumber: String): Response<ApiDataResponse<com.plusgroup.pos.network.models.PayFicheResult>>

    @GET("agent/tickets/{id}")
    suspend fun getTicketById(@Path("id") id: String): Response<ApiDataResponse<Ticket>>

    // "Elimine" sou yon SÈL tikè (rete disponib, men "Mes fiches" itilize
    // pito cancelFiche() anba a pou anile TOUT liy yon fich yon sèl kou).
    @PATCH("agent/tickets/{id}/cancel")
    suspend fun cancelTicket(@Path("id") id: String): Response<ApiMessageResponse>

    // "Elimine" nan "Mes fiches" — anile TOUT liy ki fè pati fich la.
    @PATCH("agent/tickets/fiche/{ficheNumber}/cancel")
    suspend fun cancelFiche(@Path("ficheNumber") ficheNumber: String): Response<ApiMessageResponse>

    // "Rapò" — Rapò Pasyèl pou yon jou
    @GET("agent/reports/partial")
    suspend fun getPartialReport(@Query("date") date: String? = null): Response<ApiDataResponse<PartialReport>>

    // "Rapò" — F.ELIMINER : lis fich ajan an te elimine pou yon jou
    @GET("agent/reports/eliminated")
    suspend fun getEliminatedReport(@Query("date") date: String? = null): Response<ApiDataResponse<EliminatedReport>>

    // "Rapò" — F.TIRAGE : rapò rezime pou yon peryòd (De/A) ak balans
    @GET("agent/reports/fin-tirage")
    suspend fun getFinTirageReport(
        @Query("from") from: String? = null,
        @Query("to") to: String? = null,
        @Query("drawName") drawName: String? = null,
    ): Response<ApiDataResponse<FinTirageReport>>

    // "Rapò" — F.GAGNANT : lis fich ki genyen pou yon peryòd
    @GET("agent/reports/gagnant")
    suspend fun getGagnantReport(
        @Query("from") from: String? = null,
        @Query("to") to: String? = null,
        @Query("drawName") drawName: String? = null,
    ): Response<ApiDataResponse<GagnantReport>>

    // "Rapò" — TRASACT : istwa depo/retrè/ajisteman balans
    @GET("agent/reports/transactions")
    suspend fun getTransactionsReport(
        @Query("from") from: String? = null,
        @Query("to") to: String? = null,
    ): Response<ApiListResponse<TransactionLine>>

    // "Boul Ki Soti" — nimewo ki soti pou tiraj ki gen rezilta deja antre
    // Non tout tiraj yo (menm sa ki fèmen) — filtè rapò yo
    @GET("agent/draws/names")
    suspend fun getDrawNames(): Response<ApiListResponse<com.plusgroup.pos.network.models.DrawName>>

    // Bwat mesaj (Box)
    @GET("agent/messages")
    suspend fun getMessages(): Response<ApiDataResponse<com.plusgroup.pos.network.models.AgentInbox>>

    @POST("agent/messages/read")
    suspend fun markMessagesRead(@Body body: com.plusgroup.pos.network.models.MarkReadRequest): Response<ApiMessageResponse>

    @GET("agent/draws/results")
    suspend fun getDrawResults(@Query("date") date: String? = null): Response<ApiListResponse<com.plusgroup.pos.network.models.DrawResult>>

    // "Paramèt" — Prime pa ajan, boul bloke pa ajan, paramèt tenant antye
    @GET("agent/prime")
    suspend fun getPrime(): Response<ApiDataResponse<AgentPrime>>

    // Maryaj gratis (pou montre yo sou ekran vant lan)
    @GET("agent/mariage-gratis")
    suspend fun getFreeMariageInfo(): Response<ApiDataResponse<FreeMariageInfo>>

    @GET("agent/blocked-numbers")
    suspend fun getBlockedNumbers(): Response<ApiListResponse<BlockedNumber>>

    @GET("agent/settings")
    suspend fun getCompanySettings(): Response<ApiListResponse<CompanySetting>>

    // ==================== PARYE PLIS+ (sql/040) — paryaj kach sou POS ====================
    @GET("agent/parye/info")
    suspend fun paryeInfo(): Response<com.google.gson.JsonObject>

    @GET("agent/parye/events")
    suspend fun paryeEvents(
        @Query("live") live: String? = null,
        @Query("sport") sport: String? = null,
        @Query("q") q: String? = null,
    ): Response<com.google.gson.JsonObject>

    @GET("agent/parye/events/{id}")
    suspend fun paryeEvent(@Path("id") id: String): Response<com.google.gson.JsonObject>

    @POST("agent/parye/bets")
    suspend fun paryeSell(@Body body: com.google.gson.JsonObject): Response<com.google.gson.JsonObject>

    @GET("agent/parye/bets")
    suspend fun paryeBets(@Query("from") from: String? = null, @Query("to") to: String? = null): Response<com.google.gson.JsonObject>

    /** JWÈT VITYÈL (sql/049): eta tiraj yo + vann yon tikè */
    @GET("agent/vg/state")
    suspend fun vgState(): Response<com.google.gson.JsonObject>

    @POST("agent/vg/bets")
    suspend fun vgSell(@Body body: com.google.gson.JsonObject): Response<com.google.gson.JsonObject>

    /** KÒD PATAJ (sql/048): chwa yon lòt pari ak kòt aktyèl yo */
    @GET("agent/parye/share/{code}")
    suspend fun paryeShare(@Path("code") code: String): Response<com.google.gson.JsonObject>

    @GET("agent/parye/bets/{code}")
    suspend fun paryeVerify(@Path("code") code: String): Response<com.google.gson.JsonObject>

    @POST("agent/parye/bets/{code}/pay")
    suspend fun paryePay(@Path("code") code: String): Response<com.google.gson.JsonObject>

    @POST("agent/parye/bets/{code}/cancel")
    suspend fun paryeCancel(@Path("code") code: String): Response<com.google.gson.JsonObject>

    @GET("agent/parye/report")
    suspend fun paryeReport(@Query("from") from: String? = null, @Query("to") to: String? = null): Response<com.google.gson.JsonObject>

    // Kado fèt fen ane (sql/093)
    @GET("agent/holiday")
    suspend fun holidayState(): Response<com.google.gson.JsonObject>

    @POST("agent/holiday/open")
    suspend fun holidayOpen(@Body body: com.google.gson.JsonObject): Response<com.google.gson.JsonObject>

    @POST("agent/holiday/claim")
    suspend fun holidayClaim(@Body body: com.google.gson.JsonObject): Response<com.google.gson.JsonObject>
}
