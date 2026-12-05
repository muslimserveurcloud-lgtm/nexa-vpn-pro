package com.nexavpn.pro

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Quota journalier local pour les serveurs gratuits (remis à zéro chaque jour UTC). */
object FreeQuota {
    const val FREE_TOKEN = "FREE"

    private fun key(serverId: String): String {
        val f = SimpleDateFormat("yyyyMMdd", Locale.US)
        f.timeZone = TimeZone.getTimeZone("UTC")
        return "free_" + serverId + "_" + f.format(Date())
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("nexa_free_quota", Context.MODE_PRIVATE)

    fun used(ctx: Context, serverId: String): Long = prefs(ctx).getLong(key(serverId), 0L)

    fun add(ctx: Context, serverId: String, bytes: Long): Long {
        val p = prefs(ctx)
        val k = key(serverId)
        val total = p.getLong(k, 0L) + bytes
        p.edit().putLong(k, total).apply()
        return total
    }
}
