package com.gululu.aamediamate

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import com.gululu.aamediamate.lyrics.LyricLine
import kotlin.math.abs
import kotlin.math.max

/**
 * Renders an Apple-Music-style lyric view into the artwork bitmap shown by Android Auto:
 * soft artwork-sampled gradient background, left-aligned bold sans-serif lines, bright white
 * active lyric, and softly dimmed/blurred surrounding lines.
 */
object LyricsArtworkRenderer {
    private const val SIZE = 1080
    private const val BASE = 1080f

    private data class Row(
        val index: Int,
        val part: Int,
        val text: String,
        val paint: Paint,
        val isInstrumental: Boolean = false
    )

    fun render(
        lyrics: List<LyricLine>,
        currentIndex: Int,
        albumArt: Bitmap?,
        lineStartedAtMs: Long,
        playbackSpeed: Float,
        textScale: Float,
        safeWidthRatio: Float,
        linesBefore: Int,
        linesAfter: Int,
        transitionOffsetFraction: Float = 0f
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scale = SIZE / BASE

        drawBackground(canvas, albumArt)

        val currentTextSize = 86f * textScale * scale
        val otherTextSize = 72f * textScale * scale
        val lineGap = currentTextSize * 1.65f
        val subGap = currentTextSize * 1.15f
        val safeWidth = SIZE * safeWidthRatio.coerceIn(0.35f, 0.95f)
        val columnX = (SIZE - safeWidth) / 2f

        val visibleHalf = (SIZE * 0.44f / lineGap).toInt().coerceAtLeast(1)
        val before = linesBefore.coerceIn(0, visibleHalf)
        val after = linesAfter.coerceIn(0, visibleHalf)

        val clampedTransition = transitionOffsetFraction.coerceIn(0f, 1f)
        val baseCurrentY = when (before) {
            0 -> SIZE * 0.22f
            1 -> SIZE * 0.34f
            else -> SIZE * 0.42f
        }
        val currentY = baseCurrentY + lineGap * clampedTransition

        val rows = mutableListOf<Row>()
        val start = (currentIndex - before).coerceAtLeast(0)
        val end = (currentIndex + after).coerceAtMost(lyrics.lastIndex)
        if (currentIndex == -1 && lyrics.isNotEmpty()) {
            val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = Paint.Align.LEFT
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textSize = currentTextSize
                color = Color.WHITE
            }
            rows.add(Row(-1, 0, "", activePaint, isInstrumental = true))
        }
        for (i in start..end) {
            val rawText = lyrics.getOrNull(i)?.text?.trim().orEmpty()
            val isCurrent = i == currentIndex
            val isInstrumentalLine = isCurrent && isInstrumental(rawText)
            if (rawText.isEmpty() && !isCurrent) continue
            val distance = abs(i - currentIndex)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = Paint.Align.LEFT
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textSize = if (isCurrent) currentTextSize else otherTextSize
                if (isCurrent) {
                    val activeAlpha = (255f * (1f - clampedTransition * 0.32f)).toInt().coerceIn(140, 255)
                    color = Color.argb(activeAlpha, 255, 255, 255)
                } else {
                    val baseAlpha = if (i < currentIndex) {
                        max(50, 80 - (distance - 1) * 15)
                    } else {
                        max(60, 95 - (distance - 1) * 18)
                    }
                    val alpha = if (i == currentIndex - 1 && clampedTransition > 0f) {
                        max(baseAlpha, (200f * clampedTransition).toInt())
                    } else {
                        baseAlpha
                    }
                    color = Color.argb(alpha, 255, 255, 255)
                    val blur = if (i < currentIndex) {
                        2.5f * distance
                    } else {
                        1.0f + (distance - 1) * 2.0f
                    }
                    if (blur > 0f) {
                        maskFilter = BlurMaskFilter(blur * scale, BlurMaskFilter.Blur.NORMAL)
                    }
                }
            }
            if (isInstrumentalLine) {
                rows.add(Row(i, 0, "", paint, isInstrumental = true))
            } else {
                wrapText(rawText, paint, safeWidth).forEachIndexed { part, segment ->
                    rows.add(Row(i, part, segment, paint))
                }
            }
        }

        val yByRow = layoutRows(rows, currentIndex, currentY, lineGap, subGap)

        val minRowY = max(otherTextSize * 0.85f, SIZE * 0.12f)
        val maxRowY = SIZE * 0.68f

        rows.forEach { row ->
            val y = yByRow[row] ?: (currentY + (row.index - currentIndex) * lineGap)
            if (row.index == currentIndex) {
                if (row.isInstrumental) {
                    drawInstrumentalDots(canvas, columnX, y, currentTextSize)
                } else {
                    canvas.drawText(row.text, columnX, y, row.paint)
                }
            } else if (y in minRowY..maxRowY) {
                val edgeFade = when {
                    y < SIZE * 0.18f -> ((y - minRowY) / (SIZE * 0.18f - minRowY)).coerceIn(0.25f, 1f)
                    y > SIZE * 0.60f -> ((maxRowY - y) / (maxRowY - SIZE * 0.60f)).coerceIn(0.25f, 1f)
                    else -> 1f
                }
                if (edgeFade < 1f) {
                    val fadedPaint = Paint(row.paint).apply {
                        alpha = (Color.alpha(row.paint.color) * edgeFade).toInt()
                    }
                    canvas.drawText(row.text, columnX, y, fadedPaint)
                } else {
                    canvas.drawText(row.text, columnX, y, row.paint)
                }
            }
        }

        return bitmap
    }

    private fun drawBackground(canvas: Canvas, albumArt: Bitmap?) {
        if (albumArt == null || albumArt.width <= 0 || albumArt.height <= 0) {
            val fallback = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, 0f, SIZE.toFloat(),
                    Color.rgb(34, 42, 54),
                    Color.rgb(18, 22, 30),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), fallback)
            return
        }

        // Center-crop to avoid any corner app-icon badge, then multi-pass downscale/upscale
        // for a smooth, vivid blurred album-cover background.
        val cropX = (albumArt.width * 0.12f).toInt()
        val cropY = (albumArt.height * 0.12f).toInt()
        val cropW = (albumArt.width * 0.76f).toInt().coerceAtLeast(1)
        val cropH = (albumArt.height * 0.76f).toInt().coerceAtLeast(1)
        val cropped = Bitmap.createBitmap(albumArt, cropX, cropY, cropW, cropH)
        val pass1 = Bitmap.createScaledBitmap(cropped, 48, 48, true)
        val pass2 = Bitmap.createScaledBitmap(pass1, 18, 18, true)
        val blurred = Bitmap.createScaledBitmap(pass2, SIZE, SIZE, true)
        val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(blurred, 0f, 0f, artPaint)
        if (cropped !== albumArt) cropped.recycle()
        if (pass1 !== cropped) pass1.recycle()
        if (pass2 !== pass1) pass2.recycle()
        if (blurred !== pass2) blurred.recycle()

        // Gentle scrim so white lyrics stay legible while keeping album colors vivid.
        val scrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, SIZE.toFloat(),
                Color.argb(25, 0, 0, 0),
                Color.argb(75, 0, 0, 0),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), scrim)
    }

    private fun layoutRows(
        rows: List<Row>,
        currentIndex: Int,
        currentY: Float,
        lineGap: Float,
        subGap: Float
    ): Map<Row, Float> {
        val yByRow = mutableMapOf<Row, Float>()
        val anchorIdx = rows.indexOfFirst { it.index == currentIndex && it.part == 0 }
        if (anchorIdx < 0) return yByRow

        yByRow[rows[anchorIdx]] = currentY
        for (i in anchorIdx - 1 downTo 0) {
            val prev = rows[i]
            val curr = rows[i + 1]
            val gap = if (prev.index == curr.index) subGap else lineGap
            yByRow[prev] = (yByRow[curr] ?: currentY) - gap
        }
        for (i in anchorIdx + 1 until rows.size) {
            val curr = rows[i]
            val prev = rows[i - 1]
            val gap = if (curr.index == prev.index) subGap else lineGap
            yByRow[curr] = (yByRow[prev] ?: currentY) + gap
        }
        return yByRow
    }

    private fun isInstrumental(text: String): Boolean {
        if (text.isBlank()) return true
        return text == "..." || text == "…" || text == "♪" || text == "♫" || text == "🎵" || text == "🎶"
    }

    /** Draws Apple-Music-style three white dots for instrumental breaks. */
    private fun drawInstrumentalDots(
        canvas: Canvas,
        x: Float,
        baselineY: Float,
        textSize: Float
    ) {
        val baseRadius = textSize * 0.19f
        val spacing = textSize * 0.62f
        val centerY = baselineY - textSize * 0.30f
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
        }
        for (i in 0 until 3) {
            canvas.drawCircle(x + baseRadius + i * spacing, centerY, baseRadius, dotPaint)
        }
    }

    /** Wraps text on word boundaries (char-level for overlong words). */
    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        if (paint.measureText(text) <= maxWidth) return listOf(text)
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return listOf(text)

        val result = mutableListOf<String>()
        var current = ""
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth) {
                current = candidate
                continue
            }
            if (current.isNotEmpty()) {
                result.add(current)
                current = ""
            }
            if (paint.measureText(word) <= maxWidth) {
                current = word
            } else {
                var chunk = ""
                for (ch in word) {
                    val next = chunk + ch
                    if (paint.measureText(next) <= maxWidth) {
                        chunk = next
                    } else {
                        if (chunk.isNotEmpty()) result.add(chunk)
                        chunk = ch.toString()
                    }
                }
                current = chunk
            }
        }
        if (current.isNotEmpty()) result.add(current)
        return result.ifEmpty { listOf(text) }
    }
}
