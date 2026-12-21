package com.nexavpn.pro

import android.content.Context

/**
 * Consommation persistante : les octets non encore envoyés au panel sont gardés sur le téléphone
 * (ils ne sont jamais perdus à la déconnexion) et la dernière valeur connue du panel est mémorisée.
 * Résultat : après déconnexion / reconnexion / redémarrage, l'affichage repart de la vraie consommation.
 */
object Usage {
    private fun p(ctx: Context) = ctx.getSharedPreferences("nexa_usage", Context.MODE_PRIVATE)
    private fun k(t: String) = t.trim().uppercase()

    fun pending(ctx: Context, token: String): Long = p(ctx).getLong("pending_" + k(token), 0L)

    @Synchronized
    fun addPending(ctx: Context, token: String, b: Long) {
        if (b <= 0) return
        val pr = p(ctx)
        pr.edit().putLong("pending_" + k(token), pr.getLong("pending_" + k(token), 0L) + b).commit()
    }

    @Synchronized
    fun subPending(ctx: Context, token: String, b: Long) {
        if (b <= 0) return
        val pr = p(ctx)
        pr.edit().putLong("pending_" + k(token), (pr.getLong("pending_" + k(token), 0L) - b).coerceAtLeast(0L)).commit()
    }

    fun serverUsed(ctx: Context, token: String): Long = p(ctx).getLong("used_" + k(token), -1L)

    fun setServerUsed(ctx: Context, token: String, used: Long) {
        if (used < 0) return
        p(ctx).edit().putLong("used_" + k(token), used).apply()
        VpnState.usageToken = k(token)
        VpnState.serverUsed = used
    }

    /** Charge l'état mémorisé pour ce token dans l'interface. */
    fun load(ctx: Context, token: String) {
        VpnState.usageToken = k(token)
        VpnState.serverUsed = serverUsed(ctx, token)
        VpnState.unreported = pending(ctx, token)
    }

    /** Consommation totale à afficher (panel + octets pas encore envoyés). */
    fun shown(s: Session): Long {
        if (s.token == FreeQuota.FREE_TOKEN || VpnState.usageToken != k(s.token)) {
            return s.usedBytes + (if (VpnState.connected) VpnState.sessionBytes else 0L)
        }
        return maxOf(s.usedBytes, VpnState.serverUsed) + VpnState.unreported
    }
}
