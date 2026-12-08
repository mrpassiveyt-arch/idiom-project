package com.example.export

import com.example.model.IdiomConversionResult
import com.example.model.IdiomItem
import com.example.model.computeHighlightSegments
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object WordExporter {

    fun generateDocxBytes(
        originalInput: String,
        result: IdiomConversionResult,
    ): ByteArray {
        val documentXml = buildDocumentXml(originalInput, result)

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            writeZipEntry(zip, "[Content_Types].xml", CONTENT_TYPES_XML)
            writeZipEntry(zip, "_rels/.rels", ROOT_RELS_XML)
            writeZipEntry(zip, "word/_rels/document.xml.rels", DOCUMENT_RELS_XML)
            writeZipEntry(zip, "word/styles.xml", STYLES_XML)
            writeZipEntry(zip, "word/document.xml", documentXml)
        }
        return out.toByteArray()
    }

    private fun writeZipEntry(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(StandardCharsets.UTF_8))
        zip.closeEntry()
    }

    private fun buildDocumentXml(
        originalInput: String,
        result: IdiomConversionResult,
    ): String {
        val body = StringBuilder()

        // Title: Idiom Bot
        body.append(paragraph(runs = listOf(run("Idiom Bot", bold = true, sizeHalfPts = 40)), spaceAfter = 120))

        // What you said (original input)
        if (originalInput.isNotBlank()) {
            body.append(labelParagraph("WHAT YOU SAID (ORIGINAL INPUT)"))
            body.append(paragraph(runs = listOf(run(originalInput.trim())), spaceAfter = 160))
        }

        // Sentence cards
        result.sentences.forEachIndexed { index, sentence ->
            body.append(
                paragraph(
                    runs = listOf(run("Sentence ${index + 1}", bold = true, sizeHalfPts = 28)),
                    spaceBefore = 280,
                    spaceAfter = 60,
                ),
            )
            body.append(labelParagraph("ORIGINAL"))
            body.append(paragraph(runs = listOf(run(sentence.original, colorHex = "6B665E"))))
            body.append(labelParagraph("CORRECTED"))
            body.append(paragraph(runs = listOf(run(sentence.corrected))))
            body.append(labelParagraph("WITH IDIOMS"))
            body.append(paragraph(runs = highlightedRuns(sentence.idiomatic, sentence.idioms)))

            sentence.idioms.forEach { idiom ->
                body.append(
                    paragraph(
                        runs = listOf(run(idiom.phrase, bold = true, colorHex = "C2410C", sizeHalfPts = 24)),
                        spaceBefore = 200,
                        spaceAfter = 40,
                    ),
                )
                body.append(labelParagraph("MEANING (ENGLISH)"))
                body.append(paragraph(runs = listOf(run(idiom.meaningEn))))
                body.append(labelParagraph("अर्थ (HINDI)", font = "Mangal"))
                body.append(paragraph(runs = listOf(run(idiom.meaningHi, font = "Mangal"))))
                body.append(labelParagraph("EXAMPLES"))

                idiom.examples.forEachIndexed { exIdx, example ->
                    body.append(paragraph(runs = listOf(run("• $example"))))
                    val exHi = idiom.examplesHi.getOrNull(exIdx).orEmpty()
                    if (exHi.isNotBlank()) {
                        body.append(
                            paragraph(
                                runs = listOf(run(exHi, colorHex = "6B665E", font = "Mangal")),
                                indentLeft = 360,
                            ),
                        )
                    }
                }
            }
        }

        // Complete idiomatic version
        if (result.fullText.isNotBlank()) {
            body.append(
                paragraph(
                    runs = listOf(run("Complete idiomatic version", bold = true, sizeHalfPts = 28)),
                    spaceBefore = 280,
                    spaceAfter = 60,
                ),
            )
            body.append(paragraph(runs = highlightedRuns(result.fullText, result.allIdioms)))
        }

        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:body>
    $body
    <w:sectPr>
      <w:pgSz w:w="11906" w:h="16838"/>
      <w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/>
    </w:sectPr>
  </w:body>
</w:document>"""
    }

    private fun highlightedRuns(text: String, idioms: List<IdiomItem>): List<String> =
        computeHighlightSegments(text, idioms).map { seg ->
            if (seg.isHighlighted) {
                run(seg.text, bold = true, colorHex = "C2410C", underline = true)
            } else {
                run(seg.text)
            }
        }

    private fun labelParagraph(text: String, font: String? = null): String =
        paragraph(
            runs = listOf(run(text, bold = true, sizeHalfPts = 18, colorHex = "777777", font = font)),
            spaceBefore = 120,
            spaceAfter = 20,
        )

    private fun paragraph(
        runs: List<String>,
        spaceBefore: Int = 0,
        spaceAfter: Int = 80,
        indentLeft: Int = 0,
    ): String {
        val pPr = buildString {
            append("<w:pPr>")
            append("<w:spacing w:before=\"$spaceBefore\" w:after=\"$spaceAfter\"/>")
            if (indentLeft > 0) {
                append("<w:ind w:left=\"$indentLeft\"/>")
            }
            append("</w:pPr>")
        }
        return "<w:p>$pPr${runs.joinToString("")}</w:p>"
    }

    private fun run(
        text: String,
        bold: Boolean = false,
        sizeHalfPts: Int? = null,
        colorHex: String? = null,
        underline: Boolean = false,
        font: String? = null,
    ): String {
        val rPr = buildString {
            append("<w:rPr>")
            if (font != null) {
                val escapedFont = escapeXml(font)
                append("<w:rFonts w:ascii=\"$escapedFont\" w:hAnsi=\"$escapedFont\" w:cs=\"$escapedFont\"/>")
            }
            if (bold) append("<w:b/>")
            if (colorHex != null) append("<w:color w:val=\"$colorHex\"/>")
            if (underline) append("<w:u w:val=\"single\"/>")
            if (sizeHalfPts != null) {
                append("<w:sz w:val=\"$sizeHalfPts\"/>")
                append("<w:szCs w:val=\"$sizeHalfPts\"/>")
            }
            append("</w:rPr>")
        }
        val escaped = escapeXml(text)
        return "<w:r>$rPr<w:t xml:space=\"preserve\">$escaped</w:t></w:r>"
    }

    private fun escapeXml(input: String): String =
        buildString(input.length) {
            for (ch in input) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&apos;")
                    '\n', '\r', '\t' -> append(ch)
                    else -> {
                        // Strip invalid XML 1.0 control characters if any
                        if (ch.code >= 0x20) append(ch)
                    }
                }
            }
        }

    private const val CONTENT_TYPES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
  <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
</Types>"""

    private const val ROOT_RELS_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

    private const val DOCUMENT_RELS_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

    private const val STYLES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:docDefaults>
    <w:rPrDefault>
      <w:rPr>
        <w:rFonts w:ascii="Calibri" w:hAnsi="Calibri" w:cs="Mangal"/>
        <w:sz w:val="22"/>
        <w:szCs w:val="22"/>
      </w:rPr>
    </w:rPrDefault>
  </w:docDefaults>
</w:styles>"""
}
