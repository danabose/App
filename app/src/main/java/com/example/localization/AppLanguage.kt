package com.example.localization

enum class AppLanguage(
    val code: String,
    val shortBadge: String,
    val displayName: String
) {
    ENGLISH("en", "EN", "English"),
    AMHARIC("am", "አማ", "አማርኛ"),
    AFAAN_OROMO("om", "OM", "Afaan Oromo");

    fun next(): AppLanguage {
        val values = entries
        return values[(ordinal + 1) % values.size]
    }

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: ENGLISH
    }
}
