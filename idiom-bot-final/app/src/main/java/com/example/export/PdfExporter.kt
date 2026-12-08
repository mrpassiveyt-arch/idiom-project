package com.example.export

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import com.example.model.IdiomConversionResult
import com.example.model.IdiomItem
import com.example.model.computeHighlightSegments
import java.io.ByteArrayOutputStream

object PdfExporter {
    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 36f
    private const val CONTENT_WIDTH = (PAGE_WIDTH - MARGIN * 2).toInt()
    private const val CARD_PADDING = 12f
    private const val INNER_WIDTH = (CONTENT_WIDTH - CARD_PADDING * 2).toInt()
    private const val HIGHLIGHT_INNER_WIDTH = (INNER_WIDTH - 20).toInt()

    private const val COLOR_TEXT = 0xFF1A1A1A.toInt()
    private const val COLOR_MUTED = 0xFF666666.toInt()
    private const val COLOR_ACCENT = 0xFFC2410C.toInt()
    private const val COLOR_BORDER = 0xFFDDDDDD.toInt()
    private const val COLOR_HIGHLIGHT_BG = 0xFFFFF4E5.toInt()

    fun generatePdfBytes(
        originalInput: String,
        result: IdiomConversionResult,
    ): ByteArray {
        val document = PdfDocument()
        try {
            val writer = PdfPageWriter(document)
            writer.startNewPage()

            // Title: Idiom Bot
            val titlePaint = makeTextPaint(20f, COLOR_TEXT, bold = true)
            writer.drawTextBlock("Idiom Bot", titlePaint, CONTENT_WIDTH, spacingAfter = 14f)

            // What you said (original input)
            if (originalInput.isNotBlank()) {
                val labelLayout = buildLayout("WHAT YOU SAID (ORIGINAL INPUT)", makeLabelPaint(), INNER_WIDTH)
                val bodyLayout = buildLayout(originalInput.trim(), makeTextPaint(11.5f, COLOR_TEXT), INNER_WIDTH)
                val boxHeight = CARD_PADDING * 2 + labelLayout.height + 4f + bodyLayout.height
                writer.ensureSpace(boxHeight)
                val top = writer.cursorY
                writer.drawCardFrame(top, top + boxHeight, fillColor = Color.WHITE, borderColor = COLOR_BORDER)
                var y = top + CARD_PADDING
                y = writer.drawLayoutAt(labelLayout, MARGIN + CARD_PADDING, y) + 4f
                writer.drawLayoutAt(bodyLayout, MARGIN + CARD_PADDING, y)
                writer.cursorY = top + boxHeight + 12f
            }

            // Sentence cards
            result.sentences.forEachIndexed { index, sentence ->
                val sentenceHeaderItems = buildList {
                    add(SectionPiece.Label("SENTENCE ${index + 1}"))
                    add(SectionPiece.Text(sentence.original, makeTextPaint(11f, COLOR_MUTED)))
                    add(SectionPiece.Label("CORRECTED"))
                    add(SectionPiece.Text(sentence.corrected, makeTextPaint(11.5f, COLOR_TEXT)))
                    add(SectionPiece.Label("WITH IDIOMS"))
                    add(
                        SectionPiece.HighlightBox(
                            buildHighlightedText(sentence.idiomatic, sentence.idioms),
                            makeTextPaint(12f, COLOR_TEXT, bold = true),
                        ),
                    )
                }
                val headerHeight = measureSectionPieces(sentenceHeaderItems)

                val idiomBlocks = sentence.idioms.map { idiom ->
                    buildList {
                        add(SectionPiece.Divider)
                        add(SectionPiece.Text(idiom.phrase, makeTextPaint(12f, COLOR_ACCENT, bold = true)))
                        add(SectionPiece.Label("MEANING (ENGLISH)"))
                        add(SectionPiece.Text(idiom.meaningEn, makeTextPaint(11f, COLOR_TEXT)))
                        add(SectionPiece.Label("अर्थ (HINDI)"))
                        add(SectionPiece.Text(idiom.meaningHi, makeTextPaint(11f, COLOR_TEXT)))
                        add(SectionPiece.Label("EXAMPLES"))
                        idiom.examples.forEachIndexed { exIdx, example ->
                            add(SectionPiece.Text("• $example", makeTextPaint(11f, COLOR_TEXT)))
                            val exHi = idiom.examplesHi.getOrNull(exIdx).orEmpty()
                            if (exHi.isNotBlank()) {
                                add(
                                    SectionPiece.IndentedText(
                                        exHi,
                                        makeTextPaint(10.5f, COLOR_MUTED),
                                        indent = 12f,
                                    ),
                                )
                            }
                        }
                    }
                }

                val totalCardHeight = CARD_PADDING * 2 + headerHeight + idiomBlocks.sumOf { measureSectionPieces(it).toDouble() }.toFloat()
                if (totalCardHeight <= writer.maxContentHeight) {
                    // Draw entire sentence card together cleanly
                    writer.ensureSpace(totalCardHeight)
                    val top = writer.cursorY
                    writer.drawCardFrame(top, top + totalCardHeight, fillColor = Color.WHITE, borderColor = COLOR_BORDER)
                    var y = top + CARD_PADDING
                    y = writer.drawSectionPieces(sentenceHeaderItems, y)
                    for (block in idiomBlocks) {
                        y = writer.drawSectionPieces(block, y)
                    }
                    writer.cursorY = top + totalCardHeight + 12f
                } else {
                    // Paginate inside tall sentence card without clipping text
                    writer.ensureSpace(CARD_PADDING * 2 + headerHeight)
                    val headerBoxHeight = CARD_PADDING * 2 + headerHeight
                    val top = writer.cursorY
                    writer.drawCardFrame(top, top + headerBoxHeight, fillColor = Color.WHITE, borderColor = COLOR_BORDER)
                    writer.drawSectionPieces(sentenceHeaderItems, top + CARD_PADDING)
                    writer.cursorY = top + headerBoxHeight + 6f

                    for (block in idiomBlocks) {
                        val blockH = CARD_PADDING * 2 + measureSectionPieces(block)
                        writer.ensureSpace(blockH)
                        val bTop = writer.cursorY
                        writer.drawCardFrame(bTop, bTop + blockH, fillColor = Color.WHITE, borderColor = COLOR_BORDER)
                        writer.drawSectionPieces(block, bTop + CARD_PADDING)
                        writer.cursorY = bTop + blockH + 6f
                    }
                    writer.cursorY += 6f
                }
            }

            // Complete idiomatic version
            if (result.fullText.isNotBlank()) {
                val labelLayout = buildLayout("COMPLETE IDIOMATIC VERSION", makeLabelPaint(), INNER_WIDTH)
                val fullHighlighted = buildHighlightedText(result.fullText, result.allIdioms)
                val bodyLayout = buildLayout(fullHighlighted, makeTextPaint(12f, COLOR_TEXT), INNER_WIDTH)
                val boxHeight = CARD_PADDING * 2 + labelLayout.height + 6f + bodyLayout.height
                writer.ensureSpace(boxHeight)
                val top = writer.cursorY
                writer.drawCardFrame(top, top + boxHeight, fillColor = COLOR_HIGHLIGHT_BG, borderColor = null)
                var y = top + CARD_PADDING
                y = writer.drawLayoutAt(labelLayout, MARGIN + CARD_PADDING, y) + 6f
                writer.drawLayoutAt(bodyLayout, MARGIN + CARD_PADDING, y)
                writer.cursorY = top + boxHeight + 12f
            }

            writer.finishCurrentPage()

            val outputStream = ByteArrayOutputStream()
            document.writeTo(outputStream)
            return outputStream.toByteArray()
        } finally {
            document.close()
        }
    }

    private sealed interface SectionPiece {
        data class Label(val text: String) : SectionPiece
        data class Text(val text: CharSequence, val paint: TextPaint) : SectionPiece
        data class IndentedText(val text: CharSequence, val paint: TextPaint, val indent: Float) : SectionPiece
        data class HighlightBox(val text: CharSequence, val paint: TextPaint) : SectionPiece
        data object Divider : SectionPiece
    }

    private fun measureSectionPieces(pieces: List<SectionPiece>): Float {
        var total = 0f
        for (piece in pieces) {
            total += when (piece) {
                is SectionPiece.Label -> {
                    val l = buildLayout(piece.text, makeLabelPaint(), INNER_WIDTH)
                    6f + l.height + 2f
                }
                is SectionPiece.Text -> {
                    val l = buildLayout(piece.text, piece.paint, INNER_WIDTH)
                    l.height + 3f
                }
                is SectionPiece.IndentedText -> {
                    val l = buildLayout(piece.text, piece.paint, (INNER_WIDTH - piece.indent).toInt())
                    l.height + 4f
                }
                is SectionPiece.HighlightBox -> {
                    val l = buildLayout(piece.text, piece.paint, HIGHLIGHT_INNER_WIDTH)
                    2f + 16f + l.height + 4f
                }
                SectionPiece.Divider -> 14f
            }
        }
        return total
    }

    private class PdfPageWriter(private val document: PdfDocument) {
        private var pageNumber = 0
        private var currentPage: PdfDocument.Page? = null
        private var canvas: Canvas? = null
        var cursorY: Float = MARGIN
        val maxContentHeight: Float = PAGE_HEIGHT - MARGIN * 2

        fun startNewPage() {
            finishCurrentPage()
            pageNumber += 1
            val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            val page = document.startPage(pageInfo)
            currentPage = page
            canvas = page.canvas.also { c ->
                c.drawColor(Color.WHITE)
            }
            cursorY = MARGIN
        }

        fun finishCurrentPage() {
            currentPage?.let { document.finishPage(it) }
            currentPage = null
            canvas = null
        }

        fun ensureSpace(neededHeight: Float) {
            if (cursorY + neededHeight > PAGE_HEIGHT - MARGIN && cursorY > MARGIN) {
                startNewPage()
            }
        }

        fun drawTextBlock(
            text: CharSequence,
            paint: TextPaint,
            width: Int,
            spacingAfter: Float,
        ) {
            val layout = buildLayout(text, paint, width)
            ensureSpace(layout.height.toFloat())
            cursorY = drawLayoutAt(layout, MARGIN, cursorY) + spacingAfter
        }

        fun drawLayoutAt(layout: StaticLayout, x: Float, y: Float): Float {
            val c = canvas ?: return y
            c.save()
            c.translate(x, y)
            layout.draw(c)
            c.restore()
            return y + layout.height
        }

        fun drawCardFrame(top: Float, bottom: Float, fillColor: Int, borderColor: Int?) {
            val c = canvas ?: return
            val rect = RectF(MARGIN, top, PAGE_WIDTH - MARGIN, bottom)
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = fillColor
                style = Paint.Style.FILL
            }
            c.drawRoundRect(rect, 10f, 10f, fillPaint)
            if (borderColor != null) {
                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = borderColor
                    style = Paint.Style.STROKE
                    strokeWidth = 1f
                }
                c.drawRoundRect(rect, 10f, 10f, strokePaint)
            }
        }

        fun drawSectionPieces(pieces: List<SectionPiece>, startY: Float): Float {
            val c = canvas ?: return startY
            var y = startY
            for (piece in pieces) {
                y = when (piece) {
                    is SectionPiece.Label -> {
                        val l = buildLayout(piece.text, makeLabelPaint(), INNER_WIDTH)
                        y += 6f
                        drawLayoutAt(l, MARGIN + CARD_PADDING, y) + 2f
                    }
                    is SectionPiece.Text -> {
                        val l = buildLayout(piece.text, piece.paint, INNER_WIDTH)
                        drawLayoutAt(l, MARGIN + CARD_PADDING, y) + 3f
                    }
                    is SectionPiece.IndentedText -> {
                        val l = buildLayout(piece.text, piece.paint, (INNER_WIDTH - piece.indent).toInt())
                        drawLayoutAt(l, MARGIN + CARD_PADDING + piece.indent, y) + 4f
                    }
                    is SectionPiece.HighlightBox -> {
                        val l = buildLayout(piece.text, piece.paint, HIGHLIGHT_INNER_WIDTH)
                        val boxTop = y + 2f
                        val boxBottom = boxTop + 16f + l.height
                        val rect = RectF(
                            MARGIN + CARD_PADDING,
                            boxTop,
                            PAGE_WIDTH - MARGIN - CARD_PADDING,
                            boxBottom,
                        )
                        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = COLOR_HIGHLIGHT_BG
                            style = Paint.Style.FILL
                        }
                        c.drawRoundRect(rect, 8f, 8f, bgPaint)
                        drawLayoutAt(l, MARGIN + CARD_PADDING + 10f, boxTop + 8f)
                        boxBottom + 4f
                    }
                    SectionPiece.Divider -> {
                        val linePaint = Paint().apply {
                            color = COLOR_BORDER
                            strokeWidth = 1f
                        }
                        val lineY = y + 7f
                        c.drawLine(
                            MARGIN + CARD_PADDING,
                            lineY,
                            PAGE_WIDTH - MARGIN - CARD_PADDING,
                            lineY,
                            linePaint,
                        )
                        y + 14f
                    }
                }
            }
            return y
        }
    }

    private fun buildHighlightedText(text: String, idioms: List<IdiomItem>): CharSequence {
        val builder = SpannableStringBuilder()
        for (seg in computeHighlightSegments(text, idioms)) {
            val start = builder.length
            builder.append(seg.text)
            if (seg.isHighlighted) {
                val end = builder.length
                builder.setSpan(ForegroundColorSpan(COLOR_ACCENT), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                builder.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                builder.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return builder
    }

    private fun buildLayout(text: CharSequence, paint: TextPaint, width: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(2f, 1.12f)
            .setIncludePad(false)
            .build()

    private fun makeTextPaint(sizeSp: Float, color: Int, bold: Boolean = false): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = sizeSp
            this.color = color
            typeface = if (bold) Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) else Typeface.SANS_SERIF
        }

    private fun makeLabelPaint(): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 8.5f
            color = COLOR_MUTED
            letterSpacing = 0.08f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
}
