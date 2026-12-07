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
}
