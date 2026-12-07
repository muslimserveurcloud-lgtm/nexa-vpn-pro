package com.nexavpn.pro

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.json.JSONObject

/** Inscription d'essai gratuit enregistrée sur le téléphone (sans email ni mot de passe). */
data class Trial(val code: String, val first: String, val last: String, val country: String)

class TrialStore(ctx: Context) {
    private val p = ctx.getSharedPreferences("nexa_trial", Context.MODE_PRIVATE)
    fun load(): Trial? {
        val c = p.getString("code", null) ?: return null
        return Trial(c, p.getString("first", "") ?: "", p.getString("last", "") ?: "", p.getString("country", "") ?: "")
    }
    fun save(t: Trial) = p.edit().putString("code", t.code).putString("first", t.first)
        .putString("last", t.last).putString("country", t.country).apply()
    fun clear() = p.edit().clear().apply()
}

object TrialApi {
    val CODE_RE = Regex("^TEST-NVPN-[A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{4}$")

    suspend fun register(t: Trial, deviceId: String): JSONObject = Api.rpcPublic(
        "register_trial",
        JSONObject().put("p_code", t.code).put("p_device_id", deviceId)
            .put("p_first_name", t.first).put("p_last_name", t.last).put("p_country_code", t.country)
    )

    suspend fun status(code: String, deviceId: String): JSONObject = Api.rpcPublic(
        "trial_status", JSONObject().put("p_code", code).put("p_device_id", deviceId)
    )

    fun errorText(code: String): String = when (code) {
        "invalid_token" -> "Token d'essai invalide. Format : TEST-NVPN-XXXX-XXXX-XXXX."
        "invalid_device" -> "Identifiant d'appareil invalide."
        "invalid_name" -> "Saisis ton nom et ton prénom."
        "invalid_country" -> "Sélectionne ton pays."
        "token_unavailable" -> "Ce token d'essai n'est plus disponible (expiré ou épuisé)."
        "token_already_used" -> "Ce token d'essai est déjà utilisé sur un autre appareil."
        "not_found" -> "Inscription introuvable. Réinscris-toi avec ton token d'essai."
        else -> "Erreur ($code)."
    }
}

object NetCheck {
    /** Vrai si le téléphone passe actuellement par un VPN (autre appli VPN active). */
    fun vpnActive(ctx: Context): Boolean = try {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val n = cm.activeNetwork
        val c = if (n != null) cm.getNetworkCapabilities(n) else null
        c?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    } catch (_: Throwable) { false }
}
