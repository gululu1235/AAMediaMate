package com.gululu.aamediamate.data

enum class LyricsCleanupField {
    ARTIST,
    TITLE
}

enum class LyricsCleanupAction {
    REMOVE,
    EXTRACT
}

data class LyricsCleanupRule(
    val id: String,
    val name: String,
    val field: LyricsCleanupField,
    val pattern: String,
    val isEnabled: Boolean = true,
    val action: LyricsCleanupAction = LyricsCleanupAction.REMOVE,
    val packageName: String? = null
)
