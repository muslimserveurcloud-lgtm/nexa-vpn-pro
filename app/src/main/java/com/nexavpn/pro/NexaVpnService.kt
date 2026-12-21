package com.nexavpn.pro

import android.content.Intent
import android.net.ProxyInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import hev.htproxy.TProxyService
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import java.net.URL
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Socket

class NexaVpnService : VpnService() {

    companion object {
        const val ACTION_START = "com.muslim.vpnpro.START"
        const val ACTION_STOP = "com.muslim.vpnpro.STOP"
        private const val DNS_ADDR = "198.18.0.2"
        private const val REPORT_EVERY_MS = 10_000L
        private const val NOTIF_ID = 2026
        private const val CHANNEL_ID = "nexa_vpn_status"

        fun formatBytes(bytes: Long): String {
            if (bytes < 1024) return "$bytes B"
            val exp = (Math.log(bytes.toDouble()) / Math.log(1024.0)).toInt().coerceIn(1, 4)
            val pre = "KMGT"[exp - 1]
            return String.format(java.util.Locale.US, "%.1f %cB", bytes / Math.pow(1024.0, exp.toDouble()), pre)
        }
    }

    private var tunnel: Engine? = null
    private var pfd: ParcelFileDescriptor? = null

    @Volatile private var stopping = false
    @Volatile private var nativeStarted = false
    @Volatile private var proxyMode = false
    @Volatile private var unsentBytes = 0L
    @Volatile private var token: String? = null
    @Volatile private var freeServerId: String = ""
    @Volatile private var freeLimit: Long = 0L

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopVpn("Déconnecté")
        } else if (!VpnState.connecting && !VpnState.connected) {
            startVpn()
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        stopVpn("Permission VPN retirée")
    }

    override fun onDestroy() {
        stopVpn("Déconnecté")
        super.onDestroy()
    }


    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "État du tunnel NEXA VPN",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Affiche la durée de connexion et les débits en direct"
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(
        step: String,
        connected: Boolean = false,
        connectedAt: Long = 0L,
        downText: String = "",
        upText: String = ""
    ) {
        try {
            createNotificationChannel()
            val contentIntent = PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val disconnectIntent = PendingIntent.getService(
                this,
                1,
                Intent(this, NexaVpnService::class.java).apply {
                    action = ACTION_STOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(this)
            }

            val title = if (connected) "NEXA VPN • Protégé" else "NEXA VPN • Connexion"
            val body = if (connected && downText.isNotEmpty()) "↓ $downText  •  ↑ $upText" else step

            builder.setSmallIcon(R.drawable.ic_logo)
                .setContentTitle(title)
                .setContentText(body)
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)

            if (connected && connectedAt > 0L) {
                builder.setUsesChronometer(true)
                builder.setWhen(connectedAt)
                builder.setShowWhen(true)
            } else {
                builder.setUsesChronometer(false)
                builder.setShowWhen(false)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT_WATCH) {
                builder.addAction(
                    Notification.Action.Builder(
                        null,
                        "Déconnecter",
                        disconnectIntent
                    ).build()
                )
            }

            val notif = builder.build()
            startForeground(NOTIF_ID, notif)
        } catch (_: Throwable) {}
    }

    // ------------------------------------------------------------------ démarrage

    private fun startVpn() {
        val session = Store(this).load()
        if (session == null) {
            VpnState.status = "Aucun token activé."
            stopSelf()
            return
        }
        token = session.token
        freeServerId = session.currentServer.optString("id", "free")
        freeLimit = session.currentServer.optLong("daily_limit_bytes", 0L)
        if (session.token == FreeQuota.FREE_TOKEN && freeLimit > 0 && FreeQuota.used(this, freeServerId) >= freeLimit) {
            VpnState.status = "Quota gratuit du jour atteint. Reviens demain ou active un token."
            stopSelf()
            return
        }
        stopping = false
        unsentBytes = 0L
        if (session.token != FreeQuota.FREE_TOKEN) Usage.load(this, session.token)
        VpnState.sessionBytes = 0L
        VpnState.downBps = 0L
        VpnState.upBps = 0L
        VpnState.connecting = true
        VpnState.status = "Connexion…"
        CrashLog.resetTrail()
        CrashLog.setRunning(true)

        // Journal professionnel sans nom de serveur ni informations sensibles
        VpnState.addLog("Initialisation du service...")
        updateNotification("Initialisation...")

        Thread {
            try {
                VpnState.addLog("Démarrage du tunnel sécurisé...")
                updateNotification("Démarrage du tunnel sécurisé...")
                val t: Engine = when (session.type) {
                    "ssh" -> SshTunnel(TunnelConfig.from(session))
                    "vmess", "vless", "trojan", "vitora" -> XrayEngine(this, session)
                    "udp" -> UdpCustomEngine(session)
                    "dnst", "slowdns" -> DnstEngine(session)
                    else -> SshTunnel(TunnelConfig.from(session))
                }
                t.connect()
                tunnel = t

                VpnState.addLog("Vérification de la connectivité...")
                updateNotification("Vérification du réseau...")
                val verified = checkTunnel(t.socksPort)
                if (!verified) {
                    VpnState.addLog("Échec : le serveur distant ne répond pas")
                    throw IOException("Le serveur ne répond pas aux requêtes de validation.")
                }
                VpnState.addLog("Authentification validée")
                updateNotification("Authentification validée")

                // Le composant natif est d'abord testé dans un processus séparé
                val nativeProblem = probeNative()
                val useNative = nativeProblem == null
                proxyMode = !useNative
                if (!useNative && Build.VERSION.SDK_INT < 29) {
                    throw IllegalStateException("Composant réseau indisponible sur cet appareil.")
                }

                val prefs = Prefs(this)
                val mtu = prefs.mtu
                val builder = Builder()
                    .setSession("NEXA VPN PRO")
                    .setMtu(mtu)
                    .addAddress("198.18.0.1", 32)
                    .addRoute("0.0.0.0", 0)
                    .addDnsServer(DNS_ADDR)

                try {
                    builder.addAddress("fd00:1:fd00:1::1", 128)
                    builder.addRoute("::", 0)
                } catch (_: Exception) {}

                if (proxyMode && Build.VERSION.SDK_INT >= 29) {
                    ShareNet.start(t.socksPort, loopbackOnly = true)
                    builder.setHttpProxy(ProxyInfo.buildDirectProxy("127.0.0.1", ShareNet.PORT))
                }

                try {
                    builder.addDisallowedApplication(packageName)
                } catch (_: Exception) {}

                for (pkg in prefs.excluded) {
                    try {
                        builder.addDisallowedApplication(pkg)
                    } catch (_: Exception) {}
                }

                VpnState.addLog("Configuration de l'interface réseau...")
                updateNotification("Configuration de l'interface VPN...")
                val fd = builder.establish() ?: throw IllegalStateException("Permission VPN refusée")
                pfd = fd

                val conf = File(cacheDir, "tproxy.yaml")
                val yaml = buildString {
                    append("misc:\n  task-stack-size: 81920\n")
                    append("tunnel:\n  mtu: $mtu\n")
                    append("socks5:\n  port: ${t.socksPort}\n  address: 127.0.0.1\n")
                    if (t.supportsUdp) append("  udp: 'udp'\n")
                    append("mapdns:\n  address: $DNS_ADDR\n  port: 53\n  network: 100.64.0.0\n")
                    append("  netmask: 255.192.0.0\n  cache-size: 10000\n")
                }
                conf.writeText(yaml)

                if (useNative) {
                    nativeStarted = true
                    Thread {
                        try {
                            TProxyService.TProxyStartService(conf.absolutePath, fd.fd)
                        } catch (e: Throwable) {
                            stopVpn("Interruption du service réseau")
                        }
                    }.start()
                }

                VpnState.connectedAt = System.currentTimeMillis()
                VpnState.connected = true
                VpnState.connecting = false
                VpnState.status = "Connecté"
                VpnState.addLog("Protection active")
                updateNotification("Connecté", connected = true, connectedAt = VpnState.connectedAt, downText = "0 B", upText = "0 B")
                monitor(t)
            } catch (e: Throwable) {
                val reason = friendly(e)
                VpnState.addLog("Erreur : $reason")
                try { stopVpn(reason) } catch (_: Throwable) {}
            }
        }.start()
    }

    // ------------------------------------------------------------------ vérifications du moteur

    /** Vérifie que le serveur laisse réellement passer du trafic via le SOCKS local avec DNS distant. */
    private fun checkTunnel(port: Int): Boolean {
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port))
        val targets = listOf(
            "connectivitycheck.gstatic.com",
            "cp.cloudflare.com",
            "1.1.1.1"
        )
        for (host in targets) {
            for (attempt in 1..2) {
                var s: Socket? = null
                try {
                    s = Socket(proxy)
                    s.soTimeout = 5000
                    // createUnresolved délègue la résolution DNS au tunnel distant (crucial quand la SIM locale n'a pas de crédit)
                    s.connect(InetSocketAddress.createUnresolved(host, 80), 5000)
                    val out = s.getOutputStream()
                    val req = "GET /generate_204 HTTP/1.1\r\nHost: " + host + "\r\nConnection: close\r\n\r\n"
                    out.write(req.toByteArray(Charsets.US_ASCII))
                    out.flush()
                    val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.US_ASCII))
                    val statusLine = reader.readLine() ?: ""
                    if (statusLine.startsWith("HTTP/") && (statusLine.contains("200") || statusLine.contains("204") || statusLine.contains("301") || statusLine.contains("302"))) {
                        return true
                    }
                } catch (_: Exception) {
                    try { Thread.sleep(250) } catch (_: InterruptedException) { return false }
                } finally {
                    try { s?.close() } catch (_: Exception) {}
                }
            }
        }
        return false
    }

    /** Charge la bibliothèque native dans un processus séparé. */
    private fun probeNative(): String? {
        val f = File(filesDir, "probe_result.txt")
        try { f.delete() } catch (_: Exception) {}
        startService(Intent(this, ProbeService::class.java))
        val deadline = System.currentTimeMillis() + 7000
        while (System.currentTimeMillis() < deadline) {
            if (f.exists()) {
                val r = try { f.readText().trim() } catch (_: Exception) { "" }
                if (r == "ok") return null
                if (r.startsWith("error")) return r
            }
            try { Thread.sleep(150) } catch (_: InterruptedException) { return "interrompu" }
        }
        val last = try { if (f.exists()) f.readText().trim() else "" } catch (_: Exception) { "" }
        return if (last == "start") "plantage natif lors du chargement"
        else "délai dépassé pour le test natif"
    }

    // ------------------------------------------------------------------ surveillance et consommation

    private fun monitor(t: Engine) {
        var last = 0L
        var lastTx = 0L
        var lastRx = 0L
        var lastReport = System.currentTimeMillis()
        val startedAt = System.currentTimeMillis()
        var stable = false

        while (!stopping) {
            try {
                Thread.sleep(1000)
            } catch (_: InterruptedException) {
                return
            }
            if (stopping) return
            if (!stable && System.currentTimeMillis() - startedAt > 8000) {
                stable = true
                CrashLog.setRunning(false)
            }
            if (!t.isAlive()) {
                stopVpn("Connexion au serveur perdue.")
                return
            }
            val stats = if (nativeStarted) try { TProxyService.TProxyGetStats() } catch (_: Throwable) { null } else null
            if (stats != null && stats.size >= 4) {
                val tx = stats[1]
                val rx = stats[3]
                VpnState.upBps = (tx - lastTx).coerceAtLeast(0L) * 8
                VpnState.downBps = (rx - lastRx).coerceAtLeast(0L) * 8
                lastTx = tx
                lastRx = rx
                val total = tx + rx
                unsentBytes += (total - last).coerceAtLeast(0L)
                last = total
                VpnState.sessionBytes = total
                updateNotification(
                    "Connecté",
                    connected = true,
                    connectedAt = VpnState.connectedAt,
                    downText = formatBytes(rx),
                    upText = formatBytes(tx)
                )
            }
            if (proxyMode && !nativeStarted) {
                val total = ShareNet.bytes.get()
                val d = (total - last).coerceAtLeast(0L)
                VpnState.downBps = d * 8
                VpnState.upBps = 0L
                unsentBytes += d
                last = total
                VpnState.sessionBytes = total
            }

            token?.let { if (it != FreeQuota.FREE_TOKEN) VpnState.unreported = unsentBytes + Usage.pending(this, it) }
            val now = System.currentTimeMillis()
            if (unsentBytes > 0 && now - lastReport >= REPORT_EVERY_MS) {
                lastReport = now
                val canContinue = sendUsage()
                if (!canContinue) return
            }
        }
    }

    /** Envoie la consommation non envoyée. Retourne true si la session continue, false si bloquée. */
    private fun sendUsage(): Boolean {
        val tk = token ?: return false
        val bytes = unsentBytes
        val pend = if (tk == FreeQuota.FREE_TOKEN) 0L else Usage.pending(this, tk)
        if (bytes + pend <= 0) return true
        if (tk == FreeQuota.FREE_TOKEN) {
            unsentBytes -= bytes
            val total = FreeQuota.add(this, freeServerId, bytes)
            if (freeLimit > 0 && total >= freeLimit) {
                stopVpn("Quota gratuit du jour atteint.")
                return false
            }
            return true
        }
        return try {
            val r = runBlocking { Api.reportUsage(tk, Device.boundId(this@NexaVpnService, tk), bytes + pend) }
            if (r.optBoolean("ok", false)) {
                unsentBytes -= bytes
                Usage.subPending(this, tk, pend)
                Usage.setServerUsed(this, tk, r.optLong("data_used_bytes", -1L))
                VpnState.unreported = unsentBytes + Usage.pending(this, tk)
                if (r.optBoolean("blocked", false)) {
                    stopVpn("Quota de données épuisé.")
                    return false
                }
                true
            } else {
                val err = r.optString("error", "")
                if (err.isNotEmpty()) {
                    stopVpn("Session expirée : $err")
                    return false
                }
                true
            }
        } catch (_: Exception) {
            // Tolérance aux micro-coupures réseau : on ne déconnecte pas l'utilisateur
            true
        }
    }

    // ------------------------------------------------------------------ arrêt

    @Synchronized
    private fun stopVpn(message: String) {
        if (stopping) return
        stopping = true
        try {
            stopForeground(true)
            val nm = getSystemService(NotificationManager::class.java)
            nm?.cancel(NOTIF_ID)
        } catch (_: Throwable) {}
        CrashLog.setRunning(false)
        ShareNet.stop()
        if (nativeStarted) {
            nativeStarted = false
            try { TProxyService.TProxyStopService() } catch (_: Throwable) {}
        }
        try { pfd?.close() } catch (_: Exception) {}
        pfd = null
        tunnel?.stop()
        tunnel = null
        VpnState.connected = false
        VpnState.connecting = false
        VpnState.downBps = 0L
        VpnState.upBps = 0L
        VpnState.status = message
        VpnState.addLog("Service arrêté")

        val tk0 = token
        if (tk0 != null && tk0 != FreeQuota.FREE_TOKEN) {
            // Sauvegarde sur le téléphone avant tout envoi : rien n'est perdu même sans réseau.
            if (unsentBytes > 0) { Usage.addPending(this, tk0, unsentBytes); unsentBytes = 0L }
            VpnState.unreported = Usage.pending(this, tk0)
            Thread { sendUsage() }.start()
        } else if (unsentBytes > 0) {
            Thread { sendUsage() }.start()
        }
        stopSelf()
    }

    private fun friendly(e: Throwable): String {
        val m = e.message ?: e.javaClass.simpleName
        return when {
            m.contains("ne répond pas", true) || m.contains("timeout", true) || m.contains("timed out", true) ->
                "Serveur injoignable ou hors ligne."
            m.contains("Auth fail", true) || m.contains("USERAUTH", true) ->
                "Identifiants refusés par le serveur."
            m.contains("Permission VPN refusée", true) ->
                "Autorisation VPN refusée par le système."
            else -> "Échec de connexion : $m"
        }
    }
}
