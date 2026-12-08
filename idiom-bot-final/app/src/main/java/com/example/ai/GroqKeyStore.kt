package com.example.ai

import android.content.Context
import com.example.BuildConfig

object GroqKeyStore {
    private const val PREFS_NAME = "idiom_bot_prefs"
    private const val KEY_GROQ_API = "groq_api_key"
    private const val PLACEHOLDER_KEY = "MY_GROQ_API_KEY"

    fun getApiKey(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_GROQ_API, null)?.trim().orEmpty()
        if (saved.isNotEmpty()) return saved
        val buildKey = BuildConfig.GROQ_API_KEY.trim()
        return if (buildKey.isNotEmpty() && buildKey != PLACEHOLDER_KEY) buildKey else ""
    }

    fun saveApiKey(context: Context, apiKey: String) {
        val trimmed = apiKey.trim()
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (trimmed.isEmpty()) {
            prefs.edit().remove(KEY_GROQ_API).apply()
        } else {
            prefs.edit().putString(KEY_GROQ_API, trimmed).apply()
        }
    }
}
