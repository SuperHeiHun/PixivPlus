package com.heihun.pixivplus.core.translate

/** Supported translation backends. Keep the stored values stable for backups. */
object TranslationProvider {
    const val GOOGLE = "google"
    const val OPENAI_CHAT = "openai_chat"
    const val DEFAULT_MODEL = "gpt-4o-mini"

    fun normalize(value: String): String =
        if (value.trim().equals(OPENAI_CHAT, ignoreCase = true)) OPENAI_CHAT else GOOGLE

    fun normalizeModel(value: String): String = value.trim().take(160).ifBlank { DEFAULT_MODEL }

    fun normalizeApiKey(value: String): String = value.trim().filterNot(Char::isISOControl).take(4096)
}
