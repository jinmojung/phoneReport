package com.jinmo.phonereport

import android.content.Context

/** Apps Script 주소와 토큰을 폰에 저장해 둔다. */
class Settings(context: Context) {

    private val prefs =
        context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var webAppUrl: String
        get() = prefs.getString(KEY_URL, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_URL, value.trim()).apply()

    var token: String
        get() = prefs.getString(KEY_TOKEN, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_TOKEN, value.trim()).apply()

    val isReady: Boolean
        get() = webAppUrl.startsWith("https://") && token.isNotEmpty()

    private companion object {
        const val KEY_URL = "web_app_url"
        const val KEY_TOKEN = "token"
    }
}
