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

    /** Identifiant de l'appareil (NEXA-XXXX-XXXX-XXXX), visible dès la page d'activation. */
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

    // ---------- Compte utilisateur ----------
    private val accounts = AccountStore(app)
    var account by mutableStateOf(accounts.load())
        private set
    var accountStatus by mutableStateOf<AccountStatus?>(null)
        private set
    var authBusy by mutableStateOf(false)
        private set
    var authMessage by mutableStateOf<String?>(null)
        private set
    var authInfo by mutableStateOf<String?>(null)
        private set

    init {
        if (account != null) checkStatus()
    }

    private suspend fun freshAccount(): Account? {
        val a = account ?: return null
        if (a.expiresAt - 60 > System.currentTimeMillis() / 1000) return a
        return try {
            val n = Auth.refresh(a); accounts.save(n); account = n; n
        } catch (e: Exception) {
            if (e is AuthException) signOutAccount()
            null
        }
    }

    fun clearAuthMessages() { authMessage = null; authInfo = null }

    fun signUp(first: String, last: String, email: String, pass: String, pass2: String, country: String?) {
        val f = first.trim(); val l = last.trim(); val e = email.trim().lowercase()
        authMessage = when {
            f.isEmpty() || l.isEmpty() -> "Saisis ton nom et ton prénom."
            !android.util.Patterns.EMAIL_ADDRESS.matcher(e).matches() -> "Adresse email invalide."
            pass.length < 8 -> "Mot de passe : 8 caractères minimum."
            pass != pass2 -> "Les deux mots de passe ne correspondent pas."
            country == null -> "Sélectionne ton pays."
            else -> null
        }
        if (authMessage != null) return
        viewModelScope.launch {
            authBusy = true; authInfo = null
            try {
                val a = Auth.signUp(f, l, e, pass, country!!)
                if (a != null) {
                    accounts.save(a); account = a
                    toast("Bienvenue $f ! Muslim Tech Dev te souhaite la bienvenue.")
                    checkStatus()
                } else {
                    authInfo = "Compte créé ! Confirme ton email, puis connecte-toi."
                }
            } catch (ex: AuthException) { authMessage = ex.message }
            catch (ex: Exception) { authMessage = "Connexion impossible. Vérifie ton réseau." }
            authBusy = false
        }
    }

    fun signIn(email: String, pass: String) {
        val e = email.trim().lowercase()
        if (e.isEmpty() || pass.isEmpty()) { authMessage = "Saisis ton email et ton mot de passe."; return }
        viewModelScope.launch {
            authBusy = true; authMessage = null; authInfo = null
            try {
                val a = Auth.signIn(e, pass)
                accounts.save(a); account = a
                checkStatus()
            } catch (ex: AuthException) { authMessage = ex.message }
            catch (ex: Exception) { authMessage = "Connexion impossible. Vérifie ton réseau." }
            authBusy = false
        }
    }

    fun recover(email: String) {
        val e = email.trim().lowercase()
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(e).matches()) { authMessage = "Saisis l'email de ton compte."; return }
        viewModelScope.launch {
            authBusy = true; authMessage = null; authInfo = null
            try {
                Auth.recover(e)
                authInfo = "Si un compte existe pour cet email, un lien de réinitialisation vient d'être envoyé."
            } catch (ex: AuthException) { authMessage = ex.message }
            catch (ex: Exception) { authMessage = "Connexion impossible. Vérifie ton réseau." }
            authBusy = false
        }
    }

    fun checkStatus() {
        viewModelScope.launch {
            val a = freshAccount() ?: return@launch
            try {
                accountStatus = Auth.status(a)
            } catch (ex: AuthException) {
                if (ex.message == "session_expired") signOutAccount()
            } catch (_: Exception) {}
        }
    }

    fun signOutAccount() {
        accounts.clear(); account = null; accountStatus = null; freeServers = emptyList()
    }

    fun loadFreeServers() {
        viewModelScope.launch {
            freeLoading = true
            message = null
            try {
                val a = freshAccount()
                if (a == null) {
                    message = "Connecte-toi à ton compte pour voir les serveurs gratuits."
                } else {
                    val arr = Api.freeServers(a.access)
                    freeServers = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                    if (freeServers.isEmpty()) message = "Aucun serveur gratuit disponible pour le moment."
                }
            } catch (e: Exception) {
                message = when (e.message) {
                    "approval_required" -> "Ton compte attend la validation de l'administrateur."
                    "sign_in_required" -> { signOutAccount(); "Session expirée, reconnecte-toi." }
                    else -> "Impossible de charger les serveurs gratuits. Vérifie ton réseau."
                }
                if (e.message == "approval_required") checkStatus()
            }
            freeLoading = false
        }
    }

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

    private fun toast(msg: String) {
        Toast.makeText(getApplication<Application>(), msg, Toast.LENGTH_LONG).show()
    }

    private fun activate(token: String) {
        viewModelScope.launch {
            busy = true
            message = null
            when (val r = Api.activate(token, deviceId)) {
                is Act.Ok -> {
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
                    message = "Connexion impossible. Vérifie ton réseau."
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
        else -> "Erreur inconnue ($status)."
    }
}
