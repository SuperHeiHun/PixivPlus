package com.heihun.pixivplus.feature.caption

/** A translation *state* is not proof that the host supplied a translated caption. */
internal object CaptionRecoveryPolicy {
    fun fallback(rendered: String, original: String?, cached: String?): String? {
        if (rendered.isNotBlank()) return null
        return original?.takeIf { it.isNotBlank() } ?: cached?.takeIf { it.isNotBlank() }
    }

    fun protectsTranslation(translated: Boolean, rendered: String): Boolean =
        translated && rendered.isNotBlank()
}
