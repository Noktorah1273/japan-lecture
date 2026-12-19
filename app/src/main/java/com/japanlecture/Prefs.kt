package com.japanlecture

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings

object Prefs {
    private const val FILE = "japan_lecture"
    const val KEY_ENABLED = "enabled"

    fun get(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun isEnabled(context: Context) = get(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, value: Boolean) {
        get(context).edit().putBoolean(KEY_ENABLED, value).apply()
    }

    /** Vrai si l'utilisateur a autorisé le service d'accessibilité dans les réglages. */
    fun isServiceAllowed(context: Context): Boolean {
        val wanted = ComponentName(context, JapanLectureService::class.java)
        val list = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return list.split(':').any { ComponentName.unflattenFromString(it) == wanted }
    }
}
