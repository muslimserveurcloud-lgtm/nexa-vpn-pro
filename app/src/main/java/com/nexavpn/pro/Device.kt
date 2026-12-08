package com.nexavpn.pro

import android.content.Context
import android.provider.Settings
import java.security.MessageDigest

object Device {
    /**
     * Identifiant de l'appareil : 16 caractères au total, préfixe NEXA compris
     * (ex. NEXA9F3A1C7B2E40). Stable pour un même téléphone.
     */
    fun id(ctx: Context): String {
        val a = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) ?: ""
        val seed = if (a.length >= 8) a else "nexa-device-seed"
        val h = MessageDigest.getInstance("SHA-256")
            .digest(("nexa:" + seed).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02X".format(it) }
        return "NEXA" + h.substring(0, 12)
    }

    /** Ancien format (v0.8.x) : NEXA-XXXX-XXXX-XXXX, même empreinte matérielle. */
    fun legacyId(ctx: Context): String {
        val h = id(ctx).substring(4)
        return "NEXA-" + h.substring(0, 4) + "-" + h.substring(4, 8) + "-" + h.substring(8, 12)
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("nexa_device", Context.MODE_PRIVATE)

    /** Identifiant réellement lié à ce token côté serveur (ancien ou nouveau format). */
    fun boundId(ctx: Context, token: String): String =
        prefs(ctx).getString("bound:" + token.trim().uppercase(), null) ?: id(ctx)

    fun rememberBound(ctx: Context, token: String, deviceId: String) {
        prefs(ctx).edit().putString("bound:" + token.trim().uppercase(), deviceId).apply()
    }
}
