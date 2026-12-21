package com.nexavpn.pro

import android.app.Application
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)

    /** Identifiant de l'appareil (16 caractères, NEXA compris), visible dès la page d'activation. */
    val deviceId: String = Device.id(app)

    var session by mutableStateOf(store.load())
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    private var fromImport = false

    /** Serveurs gratuits disponibles sans token. */
    var freeServers by mutableStateOf<List<org.json.JSONObject>>(emptyList())
        private set
    var freeLoading by mutableStateOf(false)
        private set

    // ---------- Essai gratuit (sans email ni mot de passe) ----------
    private val trials = TrialStore(app)
    var trial by mutableStateOf(trials.load())
        private set
    var trialStatus by mutableStateOf<String?>(null)
        private set
    var trialBusy by mutableStateOf(false)
        private set
    var trialMessage by mutableStateOf<String?>(null)
        private set
    var justRegistered by mutableStateOf(false)
        private set

    /** L'utilisateur déclare ne pas avoir de données mobiles : activation via VPN autorisée. */
    var noMobileData by mutableStateOf(false)

    init {
        if (trial != null) checkTrial()
        // Recharge la config du serveur depuis le panel à chaque ouverture :
        // une modification faite par l'admin s'applique sans ressaisir le token.
        session?.let {
            if (it.token != FreeQuota.FREE_TOKEN) {
                Usage.load(getApplication(), it.token)
                flushUsage(it.token)
                activate(it.token, silent = true)
            }
        }
    }

    /** Envoie au panel la consommation restée sur le téléphone (coupure réseau, app fermée...). */
    private fun flushUsage(token: String) {
        val app = getApplication<Application>()
        val pend = Usage.pending(app, token)
        if (pend <= 0 || VpnState.connected || VpnState.connecting) return
        viewModelScope.launch {
            try {
                val r = withContext(Dispatchers.IO) { Api.reportUsage(token, Device.boundId(app, token), pend) }
                if (r.optBoolean("ok", false)) {
                    Usage.subPending(app, token, pend)
                    Usage.setServerUsed(app, token, r.optLong("data_used_bytes", -1L))
                    VpnState.unreported = Usage.pending(app, token)
                }
            } catch (_: Exception) {}
        }
    }

    fun registerTrial(code: String, first: String, last: String, country: String?) {
        val c = code.trim().uppercase(); val f = first.trim(); val l = last.trim()
        trialMessage = when {
            !TrialApi.CODE_RE.matches(c) -> "Token d'essai invalide. Format : TEST-NVPN-XXXX-XXXX-XXXX."
            f.isEmpty() || l.isEmpty() -> "Saisis ton nom et ton prénom."
            country == null -> "Sélectionne ton pays."
            else -> null
        }
        if (trialMessage != null) return
        viewModelScope.launch {
            trialBusy = true
            try {
                val t = Trial(c, f, l, country!!)
                val r = TrialApi.register(t, deviceId)
                if (r.optBoolean("ok", false)) {
                    trials.save(t); trial = t
                    trialStatus = r.optString("status", "pending")
                    justRegistered = true
                    checkTrial()
                } else {
                    trialMessage = TrialApi.errorText(r.optString("code"))
                }
            } catch (e: Exception) {
                trialMessage = "Connexion impossible. Vérifie ton réseau."
            }
            trialBusy = false
        }
    }

    fun checkTrial() {
        val t = trial ?: return
        viewModelScope.launch {
            trialBusy = true
            try {
                val r = TrialApi.status(t.code, deviceId)
                if (r.optBoolean("ok", false)) {
                    trialStatus = r.optString("status", "pending")
                    trialMessage = null
                    if (r.optBoolean("can_access_free", false)) {
                        val arr = r.optJSONArray("servers") ?: org.json.JSONArray()
                        freeServers = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                        if (freeServers.isEmpty()) trialMessage = "Compte validé, mais aucun serveur gratuit n'est disponible pour le moment."
                    } else {
                        freeServers = emptyList()
                        if (trialStatus == "approved") trialMessage = "Ton essai est terminé (expiré ou quota atteint)."
                    }
                } else {
                    trialMessage = TrialApi.errorText(r.optString("code"))
                }
            } catch (e: Exception) {
                trialMessage = "Connexion impossible. Vérifie ton réseau."
            }
            trialBusy = false
        }
    }

    fun clearTrial() {
        trials.clear(); trial = null; trialStatus = null; trialMessage = null
        justRegistered = false; freeServers = emptyList()
    }

    fun dismissWelcome() { justRegistered = false }

    /** Utilise un serveur gratuit : crée une session locale sans token. */
    fun useFreeServer(server: org.json.JSONObject) {
        val raw = org.json.JSONObject()
            .put("free", true)
            .put("servers", org.json.JSONArray().put(server))
            .put("daily_limit_bytes", server.optLong("daily_limit_bytes", 0L))
        val s = Session(FreeQuota.FREE_TOKEN, raw)
        store.save(s)
        session = s
        message = null
    }

    fun submit(token: String) {
        val t = token.trim()
        if (t.isEmpty()) {
            message = "Saisis ton token d'activation."
            return
        }
        if (!vpnAllowed()) return
        activate(t)
    }

    fun refresh() {
        session?.let { if (it.token != FreeQuota.FREE_TOKEN) activate(it.token) }
    }

    fun logout() {
        store.clear()
        session = null
        message = null
    }

    /** Importe une configuration .nexa (texte déjà lu). */
    fun importText(raw: String?) {
        val cfg = NexaFile.parse(raw)
        if (cfg == null) {
            message = "Fichier de configuration invalide."
            toast("Fichier de configuration invalide.")
            return
        }
        val target = cfg.device
        if (target != null && !target.equals(deviceId, ignoreCase = true)) {
            val m = "Ce fichier est réservé à un autre appareil ($target). Ton identifiant : $deviceId"
            message = m
            toast(m)
            return
        }
        if (!vpnAllowed()) { toast(message ?: ""); return }
        fromImport = true
        activate(cfg.token)
    }

    /** Importe un fichier partagé ou choisi dans le sélecteur. */
    fun importUri(uri: Uri) {
        viewModelScope.launch {
            val txt = withContext(Dispatchers.IO) { NexaFile.readUri(getApplication(), uri) }
            importText(txt)
        }
    }

    /** Consigne de l'administrateur : activer avec une connexion normale, sauf sans données mobiles. */
    private fun vpnAllowed(): Boolean {
        if (!noMobileData && NetCheck.vpnActive(getApplication())) {
            message = "Coupe ton VPN et utilise une connexion normale pour activer ton token (consigne de l'administrateur). " +
                "Si tu n'as pas de données mobiles, coche « Je n'ai pas de données mobiles »."
            return false
        }
        return true
    }

    private fun toast(msg: String) {
        Toast.makeText(getApplication<Application>(), msg, Toast.LENGTH_LONG).show()
    }

    private fun activate(token: String, silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) busy = true
            message = null
            val app = getApplication<Application>()
            var usedId = deviceId
            var res = Api.activate(token, deviceId)
            // Token lié avant la v0.9.0 avec l'ancien format d'identifiant du même téléphone.
            if (res is Act.Fail && (res.status == "device_limit" || res.status.contains("appareil", ignoreCase = true))) {
                val legacy = Device.legacyId(app)
                val retry = Api.activate(token, legacy)
                if (retry is Act.Ok) { res = retry; usedId = legacy }
            }
            if (res is Act.Ok) Device.rememberBound(app, token, usedId)
            when (val r = res) {
                is Act.Ok -> {
                    Usage.load(app, token)
                    Usage.setServerUsed(app, token, r.session.usedBytes)
                    store.save(r.session)
                    session = r.session
                    if (fromImport) toast("Configuration importée : ${r.session.serverName}")
                }
                is Act.Fail -> {
                    if (r.status in setOf("invalid", "revoked", "expired")) logout()
                    message = errorText(r.status)
                    if (fromImport) toast(errorText(r.status))
                }
                is Act.NetErr -> {
                    if (!silent) message = "Connexion impossible. Vérifie ton réseau."
                    if (fromImport) toast("Connexion impossible. Vérifie ton réseau.")
                }
            }
            fromImport = false
            busy = false
        }
    }

    private fun errorText(status: String): String = when (status) {
        "invalid" -> "Token invalide."
        "revoked" -> "Ce token a été révoqué."
        "expired" -> "Ce token a expiré."
        "data_limit" -> "La limite de données de ce token est atteinte."
        "device_limit" -> "Ce token est déjà utilisé sur le nombre maximum d'appareils."
        "device_mismatch" -> "Cette configuration est réservée à un autre appareil."
        "server_unavailable" -> "Serveur indisponible. Contacte ton revendeur."
        else -> if (status.contains(' ')) status else "Erreur inconnue ($status)."
    }
}
