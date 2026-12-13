package com.gululu.aamediamate.lyrics

import com.gululu.aamediamate.data.LyricsCleanupAction
import com.gululu.aamediamate.data.LyricsCleanupField
import com.gululu.aamediamate.data.LyricsCleanupRule
import java.util.regex.Matcher
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

object LyricsCleanupManager {
    private val NAMED_GROUP_PATTERN = Regex("""\(\?<([a-zA-Z][a-zA-Z0-9]*)>""")

    /** Applies enabled global and matching per-app cleanup rules to title and artist. */
    fun applyRules(
        title: String,
        artist: String,
        rules: List<LyricsCleanupRule>,
        packageName: String? = null,
    ): Pair<String, String> {
        var cleanedTitle = title
        var cleanedArtist = artist

        rules.asSequence()
            .filter { it.isEnabled && matchesPackage(it, packageName) }
            .forEach { rule ->
                when (rule.action) {
                    LyricsCleanupAction.REMOVE -> {
                        when (rule.field) {
                            LyricsCleanupField.ARTIST -> {
                                cleanedArtist = applyRemoveRule(cleanedArtist, rule.pattern)
                            }
                            LyricsCleanupField.TITLE -> {
                                cleanedTitle = applyRemoveRule(cleanedTitle, rule.pattern)
                            }
                        }
                    }
                    LyricsCleanupAction.EXTRACT -> {
                        val source = when (rule.field) {
                            LyricsCleanupField.ARTIST -> cleanedArtist
                            LyricsCleanupField.TITLE -> cleanedTitle
                        }
                        val (extractedTitle, extractedArtist) = applyExtractRule(source, rule.pattern)
                        if (!extractedTitle.isNullOrBlank()) {
                            cleanedTitle = extractedTitle
                        }
                        if (!extractedArtist.isNullOrBlank()) {
                            cleanedArtist = extractedArtist
                        }
                    }
                }
            }

        return cleanedTitle to cleanedArtist
    }

    /** Returns true when an extract regex defines at least one of the `title` or `artist` named groups. */
    fun hasExtractNamedGroup(pattern: String): Boolean =
        NAMED_GROUP_PATTERN.findAll(pattern)
            .any { it.groupValues[1] == "title" || it.groupValues[1] == "artist" }

    private fun matchesPackage(rule: LyricsCleanupRule, packageName: String?): Boolean {
        val targetPackage = rule.packageName?.trim().orEmpty()
        return targetPackage.isEmpty() || targetPackage == packageName
    }

    private fun applyRemoveRule(value: String, pattern: String): String {
        if (pattern.isBlank() || value.isBlank()) {
            return value
        }

        return try {
            Regex(pattern).replace(value, "").trim()
        } catch (_: PatternSyntaxException) {
            value
        }
    }

    private fun applyExtractRule(value: String, pattern: String): Pair<String?, String?> {
        if (pattern.isBlank() || value.isBlank()) {
            return null to null
        }

        return try {
            val matcher = Pattern.compile(pattern).matcher(value)
            if (!matcher.find()) {
                null to null
            } else {
                val extractedTitle = matcher.optionalGroup("title")?.trim()?.takeIf { it.isNotEmpty() }
                val extractedArtist = matcher.optionalGroup("artist")?.trim()?.takeIf { it.isNotEmpty() }
                extractedTitle to extractedArtist
            }
        } catch (_: PatternSyntaxException) {
            null to null
        }
    }

    private fun Matcher.optionalGroup(name: String): String? =
        runCatching { group(name) }.getOrNull()
}
