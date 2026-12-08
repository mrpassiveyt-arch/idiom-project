package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.GroqKeyStore
import com.example.ai.IdiomCoachRepository
import com.example.export.WordExporter
import com.example.model.IdiomItem
import com.example.model.computeHighlightSegments
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IdiomBotUnitTest {

    @Test
    fun highlightSegments_matchesUsedAsAndFallsBackToPhrase() {
        val idioms = listOf(
            IdiomItem(
                phrase = "butterflies in one's stomach",
                usedAs = "butterflies in my stomach",
                meaningEn = "feeling nervous",
                meaningHi = "घबराहट होना",
                examples = listOf("I had butterflies in my stomach."),
                examplesHi = listOf("मेरे पेट में तितलियाँ उड़ रही थीं।"),
            ),
            IdiomItem(
                phrase = "passed with flying colors",
                usedAs = "",
                meaningEn = "did very well",
                meaningHi = "बहुत अच्छे अंकों से पास होना",
                examples = listOf("She passed with flying colors."),
                examplesHi = listOf("वह बहुत अच्छे अंकों से पास हुई।"),
            ),
        )

        val text = "I had butterflies in my stomach, but I passed with flying colors."
        val segments = computeHighlightSegments(text, idioms)

        assertEquals(5, segments.size)
        assertEquals("I had ", segments[0].text)
        assertEquals(false, segments[0].isHighlighted)
        assertEquals("butterflies in my stomach", segments[1].text)
        assertEquals(true, segments[1].isHighlighted)
        assertEquals(", but I ", segments[2].text)
        assertEquals(false, segments[2].isHighlighted)
        assertEquals("passed with flying colors", segments[3].text)
        assertEquals(true, segments[3].isHighlighted)
        assertEquals(".", segments[4].text)
        assertEquals(false, segments[4].isHighlighted)
    }

    @Test
    fun parseConversionJson_parsesAllFields() {
        val raw = """
            {
              "sentences": [
                {
                  "original": "i was nervous before exam",
                  "corrected": "I was nervous before the exam.",
                  "idiomatic": "I had butterflies in my stomach before the exam.",
                  "idioms": [
                    {
                      "phrase": "butterflies in your stomach",
                      "used_as": "butterflies in my stomach",
                      "meaning_en": "A nervous feeling before an important event.",
                      "meaning_hi": "किसी महत्वपूर्ण काम से पहले घबराहट महसूस होना।",
                      "examples": [
                        "She had butterflies in her stomach before her speech.",
                        "He always gets butterflies in his stomach on stage."
                      ],
                      "examples_hi": [
                        "भाषण से पहले उसे घबराहट हो रही थी।",
                        "मंच पर जाने से पहले उसे हमेशा घबराहट होती है।"
                      ]
                    }
                  ]
                }
              ],
              "full_text": "I had butterflies in my stomach before the exam."
            }
        """.trimIndent()

        val result = IdiomCoachRepository.parseConversionJson(raw)
        assertEquals(1, result.sentences.size)
        assertEquals("I was nervous before the exam.", result.sentences[0].corrected)
        assertEquals("butterflies in my stomach", result.sentences[0].idioms[0].usedAs)
        assertEquals(2, result.sentences[0].idioms[0].examplesHi.size)
        assertEquals("I had butterflies in my stomach before the exam.", result.fullText)

        val fenced = "```json\n$raw\n```"
        val fencedResult = IdiomCoachRepository.parseConversionJson(fenced)
        assertEquals(1, fencedResult.sentences.size)
        assertEquals(result.fullText, fencedResult.fullText)
    }

    @Test
    fun wordAndPdfExporters_produceValidFilesWithHindi() {
        val raw = """
            {
              "sentences": [
                {
                  "original": "i did well",
                  "corrected": "I did well.",
                  "idiomatic": "I passed with flying colors.",
                  "idioms": [
                    {
                      "phrase": "with flying colors",
                      "used_as": "with flying colors",
                      "meaning_en": "With great success.",
                      "meaning_hi": "शानदार सफलता के साथ।",
                      "examples": ["He passed with flying colors."],
                      "examples_hi": ["उसने शानदार सफलता के साथ परीक्षा पास की।"]
                    }
                  ]
                }
              ],
              "full_text": "I passed with flying colors."
            }
        """.trimIndent()
        val parsed = IdiomCoachRepository.parseConversionJson(raw)

        // Verify Word (.docx)
        val docxBytes = WordExporter.generateDocxBytes("i did well", parsed)
        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(docxBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entries[entry.name] = String(zis.readBytes(), StandardCharsets.UTF_8)
                entry = zis.nextEntry
            }
        }

        assertTrue(entries.containsKey("[Content_Types].xml"))
        assertTrue(entries.containsKey("word/document.xml"))
        val docXml = entries.getValue("word/document.xml")
        assertTrue(docXml.contains("Idiom Bot"))
        assertTrue(docXml.contains("WHAT YOU SAID (ORIGINAL INPUT)"))
        assertTrue(docXml.contains("Mangal"))
        assertTrue(docXml.contains("शानदार सफलता के साथ।"))
        assertTrue(docXml.contains("Complete idiomatic version"))
    }

    @Test
    fun groqKeyStoreAndErrorParser_workCorrectly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        GroqKeyStore.saveApiKey(context, "  gsk_test_12345  ")
        assertEquals("gsk_test_12345", GroqKeyStore.getApiKey(context))

        GroqKeyStore.saveApiKey(context, "")
        assertEquals("", GroqKeyStore.getApiKey(context))

        val parsedErr = IdiomCoachRepository.parseGroqErrorMessage(
            """{"error":{"message":"Invalid API Key","type":"invalid_request_error"}}""",
            401,
        )
        assertEquals("Invalid API Key", parsedErr)

        val modelsJson = """
            {
              "data": [
                {"id": "whisper-large-v3", "active": true},
                {"id": "safety-gpt-oss-20b", "active": true},
                {"id": "openai/gpt-oss-20b", "active": true},
                {"id": "openai/gpt-oss-120b", "active": true},
                {"id": "inactive-model", "active": false}
              ]
            }
        """.trimIndent()
        val ranked = IdiomCoachRepository.parseAndRankModels(modelsJson)
        assertEquals(listOf("openai/gpt-oss-120b", "openai/gpt-oss-20b"), ranked)
    }
}
