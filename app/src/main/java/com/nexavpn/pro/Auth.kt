package com.nexavpn.pro

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** Compte utilisateur (Supabase Auth) : jetons stockés localement. */
data class Account(
    val access: String,
    val refresh: String,
    val expiresAt: Long,
    val email: String,
    val firstName: String
)

class AuthException(msg: String) : Exception(msg)

class AccountStore(ctx: Context) {
    private val p = ctx.getSharedPreferences("nexa_account", Context.MODE_PRIVATE)
    fun load(): Account? {
        val a = p.getString("access", null) ?: return null
        val r = p.getString("refresh", null) ?: return null
        return Account(a, r, p.getLong("exp", 0L), p.getString("email", "") ?: "", p.getString("first", "") ?: "")
    }
    fun save(a: Account) {
        p.edit().putString("access", a.access).putString("refresh", a.refresh).putLong("exp", a.expiresAt)
            .putString("email", a.email).putString("first", a.firstName).apply()
    }
    fun clear() = p.edit().clear().apply()
}

data class AccountStatus(val status: String, val active: Boolean, val canAccessFree: Boolean)

object Auth {
    private data class Resp(val code: Int, val body: JSONObject)

    private suspend fun call(url: String, method: String, body: JSONObject?, bearer: String?): Resp =
        withContext(Dispatchers.IO) {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.requestMethod = method
                c.connectTimeout = 15000
                c.readTimeout = 20000
                c.setRequestProperty("apikey", Config.SUPABASE_KEY)
                c.setRequestProperty("Authorization", "Bearer ${bearer ?: Config.SUPABASE_KEY}")
                if (body != null) {
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                }
                val code = c.responseCode
                val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
                val json = try { if (text.isBlank()) JSONObject() else JSONObject(text) } catch (_: Exception) { JSONObject() }
                Resp(code, json)
            } finally {
                c.disconnect()
            }
        }

    private fun errText(b: JSONObject): String {
        val code = b.optString("error_code", b.optString("error", ""))
        val msg = b.optString("msg", b.optString("error_description", b.optString("message", "")))
        return when {
            code == "invalid_credentials" || msg.contains("Invalid login", true) -> "Email ou mot de passe incorrect."
            code == "user_already_exists" || msg.contains("already registered", true) -> "Un compte existe déjà avec cet email."
            code == "email_not_confirmed" -> "Confirme d'abord ton email (regarde ta boîte de réception)."
            code == "weak_password" || msg.contains("password", true) && msg.contains("characters", true) -> "Mot de passe trop faible (8 caractères minimum)."
            code == "over_email_send_rate_limit" || msg.contains("rate limit", true) -> "Trop de tentatives. Réessaie dans quelques minutes."
            code == "email_address_invalid" || msg.contains("invalid", true) && msg.contains("email", true) -> "Adresse email invalide."
            msg.isNotBlank() -> msg
            else -> "Erreur, réessaie."
        }
    }

    private fun toAccount(b: JSONObject, email: String): Account {
        val user = b.optJSONObject("user")
        val meta = user?.optJSONObject("user_metadata")
        val exp = b.optLong("expires_at", 0L).let { if (it > 0) it else System.currentTimeMillis() / 1000 + b.optLong("expires_in", 3600) }
        return Account(
            b.getString("access_token"), b.getString("refresh_token"), exp,
            user?.optString("email", email) ?: email, meta?.optString("first_name", "") ?: ""
        )
    }

    /** Retourne un compte si la session est ouverte directement, null si l'email doit être confirmé. */
    suspend fun signUp(first: String, last: String, email: String, password: String, country: String): Account? {
        val body = JSONObject().put("email", email).put("password", password)
            .put("data", JSONObject().put("first_name", first).put("last_name", last).put("country_code", country))
        val r = call("${Config.SUPABASE_URL}/auth/v1/signup", "POST", body, null)
        if (r.code !in 200..299) throw AuthException(errText(r.body))
        return if (r.body.has("access_token")) toAccount(r.body, email) else null
    }

    suspend fun signIn(email: String, password: String): Account {
        val r = call("${Config.SUPABASE_URL}/auth/v1/token?grant_type=password", "POST",
            JSONObject().put("email", email).put("password", password), null)
        if (r.code !in 200..299) throw AuthException(errText(r.body))
        return toAccount(r.body, email)
    }

    suspend fun refresh(a: Account): Account {
        val r = call("${Config.SUPABASE_URL}/auth/v1/token?grant_type=refresh_token", "POST",
            JSONObject().put("refresh_token", a.refresh), null)
        if (r.code !in 200..299) throw AuthException("session_expired")
        return toAccount(r.body, a.email)
    }

    suspend fun recover(email: String) {
        val r = call("${Config.SUPABASE_URL}/auth/v1/recover", "POST", JSONObject().put("email", email), null)
        if (r.code !in 200..299) throw AuthException(errText(r.body))
    }

    suspend fun status(a: Account): AccountStatus {
        val r = call("${Config.PORTAL_URL}/api/public/account-status", "GET", null, a.access)
        if (r.code == 401) throw AuthException("session_expired")
        if (r.code !in 200..299 || !r.body.optBoolean("ok", false)) throw AuthException(r.body.optString("code", "service_unavailable"))
        return AccountStatus(r.body.optString("status", "pending"), r.body.optBoolean("active", true), r.body.optBoolean("can_access_free", false))
    }
}

/** Pays acceptés par le panneau (codes ISO), avec drapeau et nom en français. */
object Countries {
    private const val CODES = "AD AE AF AG AI AL AM AO AQ AR AS AT AU AW AX AZ BA BB BD BE BF BG BH BI BJ BL BM BN BO BQ BR BS BT BV BW BY BZ CA CC CD CF CG CH CI CK CL CM CN CO CR CU CV CW CX CY CZ DE DJ DK DM DO DZ EC EE EG EH ER ES ET FI FJ FK FM FO FR GA GB GD GE GF GG GH GI GL GM GN GP GQ GR GS GT GU GW GY HK HM HN HR HT HU ID IE IL IM IN IO IQ IR IS IT JE JM JO JP KE KG KH KI KM KN KP KR KW KY KZ LA LB LC LI LK LR LS LT LU LV LY MA MC MD ME MF MG MH MK ML MM MN MO MP MQ MR MS MT MU MV MW MX MY MZ NA NC NE NF NG NI NL NO NP NR NU NZ OM PA PE PF PG PH PK PL PM PN PR PS PT PW PY QA RE RO RS RU RW SA SB SC SD SE SG SH SI SJ SK SL SM SN SO SR SS ST SV SX SY SZ TC TD TF TG TH TJ TK TL TM TN TO TR TT TV TW TZ UA UG UM US UY UZ VA VC VE VG VI VN VU WF WS YE YT ZA ZM ZW"
    data class C(val code: String, val name: String, val flag: String)

    fun flag(code: String): String {
        val b = 0x1F1E6 - 'A'.code
        return String(Character.toChars(b + code[0].code)) + String(Character.toChars(b + code[1].code))
    }

    val all: List<C> by lazy {
        val fr = Locale.FRENCH
        val first = listOf("CM", "CD", "CI", "SN", "GA", "CG", "TD", "CF", "BJ", "TG", "BF", "ML", "GN", "NE", "FR")
        val list = CODES.split(" ").filter { it.length == 2 }.distinct().map {
            C(it, Locale("", it).getDisplayCountry(fr).ifBlank { it }, flag(it))
        }
        val top = first.mapNotNull { c -> list.firstOrNull { it.code == c } }
        top + list.filter { it.code !in first }.sortedBy { it.name }
    }
}
