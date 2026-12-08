package com.example.model

data class IdiomItem(
    val phrase: String,
    val usedAs: String,
    val meaningEn: String,
    val meaningHi: String,
    val examples: List<String>,
    val examplesHi: List<String>,
)

data class SentenceResult(
    val original: String,
    val corrected: String,
    val idiomatic: String,
    val idioms: List<IdiomItem>,
)

data class IdiomConversionResult(
    val sentences: List<SentenceResult>,
    val fullText: String,
) {
    val allIdioms: List<IdiomItem>
        get() = sentences.flatMap { it.idioms }
}

data class TextSegment(
    val text: String,
    val isHighlighted: Boolean,
)

/**
 * Splits [text] into highlighted and non-highlighted segments by matching each idiom's
 * [IdiomItem.usedAs] (falling back to [IdiomItem.phrase]) case-insensitively without overlaps.
 */
fun computeHighlightSegments(text: String, idioms: List<IdiomItem>): List<TextSegment> {
    if (text.isEmpty()) return emptyList()
    val lowerText = text.lowercase()
    val ranges = mutableListOf<IntRange>()

    for (idiom in idioms) {
        val candidates = listOf(idiom.usedAs, idiom.phrase)
        for (candidate in candidates) {
            val trimmed = candidate.trim()
            if (trimmed.isEmpty()) continue
            val index = lowerText.indexOf(trimmed.lowercase())
            if (index >= 0) {
                ranges.add(index until (index + trimmed.length))
                break
            }
        }
    }

    ranges.sortBy { it.first }
    val segments = mutableListOf<TextSegment>()
    var pos = 0
    for (range in ranges) {
        if (range.first < pos) continue
        if (range.first > pos) {
            segments.add(TextSegment(text.substring(pos, range.first), isHighlighted = false))
        }
        segments.add(TextSegment(text.substring(range.first, range.last + 1), isHighlighted = true))
        pos = range.last + 1
    }
    if (pos < text.length) {
        segments.add(TextSegment(text.substring(pos), isHighlighted = false))
    }
    return segments
}
