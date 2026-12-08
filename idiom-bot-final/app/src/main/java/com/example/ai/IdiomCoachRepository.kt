package com.example.ai

import android.util.Log
import com.example.model.IdiomConversionResult
import com.example.model.IdiomItem
import com.example.model.SentenceResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "IdiomCoachRepository"
private const val GROQ_CHAT_URL = "https://api.groq.com/openai/v1/chat/completions"
private const val GROQ_MODELS_URL = "https://api.groq.com/openai/v1/models"

private val DEFAULT_FALLBACK_MODELS = listOf(
    "openai/gpt-oss-120b",
    "llama-3.3-70b-versatile",
    "openai/gpt-oss-20b",
    "llama-3.1-8b-instant",
)

private val PREFERRED_MODEL_ORDER = listOf(
    "llama-3.3-70b-versatile",
    "openai/gpt-oss-120b",
    "meta-llama/llama-4-maverick-17b-128e-instruct",
    "meta-llama/llama-4-scout-17b-16e-instruct",
    "qwen/qwen3-32b",
    "openai/gpt-oss-20b",
    "llama-3.1-8b-instant",
)

private val NON_CHAT_MODEL_KEYWORDS = listOf(
    "whisper",
    "tts",
    "orpheus",
    "playai",
    "guard",
    "safety",
    "safeguard",
    "shield",
    "moderation",
    "embed",
    "rerank",
    "distil-whisper",
)

private const val IDIOM_COACH_INSTRUCTION = """You are an English idiom coach. The user gives English sentences (possibly from speech, so fix punctuation and casing). For EACH sentence:
1. original: the sentence as given.
2. corrected: the grammatically corrected version.
3. idiomatic: a rewrite of the corrected sentence that uses at least one natural English idiom or phrase WITHOUT changing the meaning.
4. idioms: every idiom or phrasal expression used, each with phrase, used_as (the exact words as they appear inside idiomatic, so they can be highlighted), meaning_en (simple English meaning), meaning_hi (meaning in Hindi, Devanagari script), examples (2 new example sentences in English), and examples_hi (a short Hindi translation of each example, same order).
Return ONLY valid JSON matching this exact structure (no markdown, no extra text): {"sentences":[{"original":"","corrected":"","idiomatic":"","idioms":[{"phrase":"","used_as":"","meaning_en":"","meaning_hi":"","examples":[""],"examples_hi":[""]}]}],"full_text":"all idiomatic sentences joined as one paragraph"}"""

class GroqAuthException(message: String) : Exception(message)
class GroqRateLimitException(message: String) : Exception(message)
class GroqApiException(val statusCode: Int, message: String) : Exception(message)

class IdiomCoachRepository(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build(),
) {

    @Volatile
    private var cachedModelsKey: String = ""

    @Volatile
    private var cachedModels: List<String> = emptyList()

    suspend fun convertSentences(userInput: String, apiKey: String): IdiomConversionResult {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            throw GroqAuthException("Please enter your Groq API key to continue.")
        }

        val candidates = resolveAvailableModels(trimmedKey)
        var lastError: Exception? = null

        for (model in candidates.take(6)) {
            try {
                val rawContent = requestWithJsonFallback(model, userInput, trimmedKey)
                if (rawContent.isNotBlank()) {
                    return parseConversionJson(rawContent)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: GroqAuthException) {
                cachedModelsKey = ""
                cachedModels = emptyList()
                throw e
            } catch (e: GroqRateLimitException) {
                Log.w(TAG, "Model $model rate limited; trying next available model", e)
                lastError = e
            } catch (e: GroqApiException) {
                if (e.statusCode in setOf(400, 403, 404, 422, 429, 500, 502, 503, 504)) {
                    Log.w(TAG, "Model $model unavailable (HTTP ${e.statusCode}: ${e.message}); trying next", e)
                    lastError = e
                } else {
                    throw e
                }
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Model $model produced invalid output (${e.message}); trying next", e)
                lastError = e
            }
        }

        throw lastError ?: IllegalStateException("No available Groq chat models succeeded for your API key.")
    }

    private suspend fun resolveAvailableModels(apiKey: String): List<String> {
        if (cachedModelsKey == apiKey && cachedModels.isNotEmpty()) {
            return cachedModels
        }
        return try {
            val request = Request.Builder()
                .url(GROQ_MODELS_URL)
                .addHeader("Authorization", "Bearer $apiKey")
                .get()
                .build()
            val body = executeCall(request)
            val discovered = parseAndRankModels(body)
            if (discovered.isNotEmpty()) {
                cachedModelsKey = apiKey
                cachedModels = discovered
                discovered
            } else {
                DEFAULT_FALLBACK_MODELS
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GroqAuthException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query /v1/models; using default model list", e)
            DEFAULT_FALLBACK_MODELS
        }
    }

    private suspend fun requestWithJsonFallback(
        model: String,
        userInput: String,
        apiKey: String,
    ): String {
        return try {
            requestChatCompletion(
                model = model,
                userInput = userInput,
                apiKey = apiKey,
                enforceJsonObject = true,
            )
        } catch (e: GroqApiException) {
            if (e.statusCode == 400 && e.message.orEmpty().contains("json", ignoreCase = true)) {
                Log.w(TAG, "Model $model rejected json_object format; retrying without response_format")
                requestChatCompletion(
                    model = model,
                    userInput = userInput,
                    apiKey = apiKey,
                    enforceJsonObject = false,
                )
            } else {
                throw e
            }
        }
    }

    private suspend fun requestChatCompletion(
        model: String,
        userInput: String,
        apiKey: String,
        enforceJsonObject: Boolean,
    ): String {
        val payload = JSONObject().apply {
            put("model", model)
            put(
                "messages",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("role", "system")
                            put("content", IDIOM_COACH_INSTRUCTION)
                        },
                    )
                    put(
                        JSONObject().apply {
                            put("role", "user")
                            put("content", userInput)
                        },
                    )
                },
            )
            put("temperature", 0.3)
            put("max_tokens", 4096)
            if (enforceJsonObject) {
                put("response_format", JSONObject().put("type", "json_object"))
            }
        }

        val mediaType = "application/json; charset=utf-8".toMediaType()
        val request = Request.Builder()
            .url(GROQ_CHAT_URL)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(mediaType))
            .build()

        val responseText = executeCall(request)
        val root = JSONObject(responseText)
        val choices = root.optJSONArray("choices")
            ?: throw IllegalStateException("Unexpected Groq response format.")
        if (choices.length() == 0) {
            throw IllegalStateException("Groq returned no choices.")
        }
        return choices.getJSONObject(0)
            .getJSONObject("message")
            .optString("content", "")
    }

    private suspend fun executeCall(request: Request): String =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }

            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(e)
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        response.use { res ->
                            val body = res.body?.string().orEmpty()
                            if (!res.isSuccessful) {
                                val errorMessage = parseGroqErrorMessage(body, res.code)
                                val mappedException: Exception = when (res.code) {
                                    401 -> GroqAuthException("Invalid Groq API key. Please check and update your key.")
                                    429 -> GroqRateLimitException(errorMessage)
                                    else -> GroqApiException(res.code, errorMessage)
                                }
                                if (continuation.isActive) {
                                    continuation.resumeWithException(mappedException)
                                }
                                return
                            }
                            if (continuation.isActive) {
                                continuation.resume(body)
                            }
                        }
                    }
                },
            )
        }

    companion object {
        fun parseAndRankModels(modelsResponseBody: String): List<String> {
            val root = JSONObject(modelsResponseBody)
            val data = root.optJSONArray("data") ?: return emptyList()
            val chatModels = mutableListOf<String>()

            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val id = item.optString("id", "").trim()
                if (id.isEmpty()) continue
                val active = if (item.has("active")) item.optBoolean("active", true) else true
                if (!active) continue

                val lower = id.lowercase()
                if (NON_CHAT_MODEL_KEYWORDS.any { kw -> kw in lower }) continue
                chatModels.add(id)
            }

            return chatModels.sortedWith(
                compareBy<String>(
                    { model ->
                        val idx = PREFERRED_MODEL_ORDER.indexOf(model)
                        if (idx >= 0) idx else Int.MAX_VALUE
                    },
                    { model ->
                        val lower = model.lowercase()
                        when {
                            "120b" in lower || "70b" in lower -> 0
                            "32b" in lower || "27b" in lower -> 1
                            "llama-4" in lower || "qwen" in lower -> 2
                            "20b" in lower || "17b" in lower -> 3
                            "compound" in lower -> 5
                            else -> 4
                        }
                    },
                    { it },
                ),
            )
        }

        fun parseGroqErrorMessage(body: String, statusCode: Int): String {
            return try {
                val root = JSONObject(body)
                val err = root.optJSONObject("error")
                val msg = err?.optString("message", "").orEmpty()
                msg.ifBlank { "Groq API error (HTTP $statusCode)" }
            } catch (_: Exception) {
                "Groq API error (HTTP $statusCode)"
            }
        }

        fun extractJsonObject(raw: String): String {
            var cleaned = raw.trim()
            if (cleaned.startsWith("```")) {
                cleaned = cleaned
                    .removePrefix("```json")
                    .removePrefix("```JSON")
                    .removePrefix("```")
                    .trimStart()
                if (cleaned.endsWith("```")) {
                    cleaned = cleaned.removeSuffix("```").trimEnd()
                }
            }
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            if (start >= 0 && end > start) {
                return cleaned.substring(start, end + 1)
            }
            return cleaned
        }

        fun parseConversionJson(rawJson: String): IdiomConversionResult {
            val root = JSONObject(extractJsonObject(rawJson))
            val sentencesArray = root.optJSONArray("sentences") ?: JSONArray()
            val sentences = buildList {
                for (i in 0 until sentencesArray.length()) {
                    val sObj = sentencesArray.optJSONObject(i) ?: continue
                    val idiomsArray = sObj.optJSONArray("idioms") ?: JSONArray()
                    val idioms = buildList {
                        for (j in 0 until idiomsArray.length()) {
                            val mObj = idiomsArray.optJSONObject(j) ?: continue
                            val examples = mObj.optJSONArray("examples").toStringList()
                            val examplesHi = mObj.optJSONArray("examples_hi").toStringList()
                            add(
                                IdiomItem(
                                    phrase = mObj.optString("phrase", ""),
                                    usedAs = mObj.optString("used_as", ""),
                                    meaningEn = mObj.optString("meaning_en", ""),
                                    meaningHi = mObj.optString("meaning_hi", ""),
                                    examples = examples,
                                    examplesHi = examplesHi,
                                ),
                            )
                        }
                    }
                    add(
                        SentenceResult(
                            original = sObj.optString("original", ""),
                            corrected = sObj.optString("corrected", ""),
                            idiomatic = sObj.optString("idiomatic", ""),
                            idioms = idioms,
                        ),
                    )
                }
            }
            if (sentences.isEmpty()) {
                throw IllegalStateException("No sentences returned in AI response.")
            }
            val fullText = root.optString("full_text", "")
            return IdiomConversionResult(sentences = sentences, fullText = fullText)
        }

        private fun JSONArray?.toStringList(): List<String> {
            if (this == null) return emptyList()
            return buildList {
                for (i in 0 until length()) {
                    val value = optString(i, "")
                    if (value.isNotBlank()) add(value)
                }
            }
        }
    }
}
