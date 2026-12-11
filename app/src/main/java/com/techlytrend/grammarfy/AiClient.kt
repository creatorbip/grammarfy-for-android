package com.techlytrend.grammarfy

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object AiClient {

    private fun buildPrompt(text: String, mode: String): String {
        return when (mode) {
            "fix-grammar" -> "You are a strict proofreader. Fix ONLY spelling, punctuation, and grammatical errors in the text below. Do NOT rewrite sentences unless grammatically wrong. Keep the exact same language and tone. Return ONLY the corrected text without quotes or explanations:\n\n$text"
            "translate-english" -> "Translate the following text into natural, fluent, and polished English (improved writing style) preserving exact meaning. Return ONLY the translated English text:\n\n$text"
            else -> "You are an expert editor. Rewrite and polish the text below to make it sound much more natural, fluent, and well-structured while preserving the original meaning and language. Return ONLY the improved text:\n\n$text"
        }
    }

    suspend fun processText(context: Context, text: String, mode: String): Pair<String, String> =
        withContext(Dispatchers.IO) {
            val prefs = context.getSharedPreferences("grammarfy_prefs", Context.MODE_PRIVATE)
            val primary = prefs.getString("primary", "groq") ?: "groq"
            val groqKey = prefs.getString("groqKey", "") ?: ""
            val geminiKey = prefs.getString("geminiKey", "") ?: ""
            val openaiKey = prefs.getString("openaiKey", "") ?: ""
            val claudeKey = prefs.getString("claudeKey", "") ?: ""

            data class Provider(val id: String, val name: String, val key: String, val fn: (String, String) -> String)

            val providers = listOf(
                Provider("groq", "Groq", groqKey, ::callGroq),
                Provider("gemini", "Gemini", geminiKey, ::callGemini),
                Provider("openai", "OpenAI", openaiKey, ::callOpenAI),
                Provider("claude", "Claude", claudeKey, ::callClaude)
            ).filter { it.key.length > 5 }
                .sortedBy { if (it.id == primary) 0 else 1 }

            if (providers.isEmpty()) {
                throw Exception("অ্যাপটি ওপেন করে অন্তত একটি AI-এর API Key সেভ করুন।")
            }

            val prompt = buildPrompt(text, mode)
            val errors = mutableListOf<String>()

            for (p in providers) {
                try {
                    val res = p.fn(p.key, prompt)
                    if (res.isNotBlank()) return@withContext Pair(res.trim(), p.name)
                } catch (e: Exception) {
                    errors.add("${p.name}: ${e.message}")
                }
            }
            throw Exception(errors.joinToString(" | "))
        }

    private fun postJson(urlStr: String, headers: Map<String, String>, body: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 20000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        return stream.bufferedReader().use { it.readText() }
    }

    private fun callGroq(key: String, prompt: String): String {
        val body = JSONObject().apply {
            put("model", "llama-3.3-70b-versatile")
            put("temperature", 0.4)
            put("messages", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("content", prompt)
            }))
        }.toString()
        val resp = JSONObject(postJson("https://api.groq.com/openai/v1/chat/completions", mapOf("Authorization" to "Bearer $key"), body))
        if (resp.has("error")) throw Exception(resp.getJSONObject("error").getString("message"))
        return resp.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
    }

    private fun callGemini(key: String, prompt: String): String {
        val models = listOf("gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-3.5-flash-lite")
        var lastErr = "Gemini busy"
        for (m in models) {
            val body = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                }))
            }.toString()
            val resp = JSONObject(
                postJson(
                    "https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent",
                    mapOf("x-goog-api-key" to key),
                    body
                )
            )
            if (!resp.has("error")) {
                return resp.getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
            }
            lastErr = resp.getJSONObject("error").optString("message", lastErr)
        }
        throw Exception(lastErr)
    }

    private fun callOpenAI(key: String, prompt: String): String {
        val body = JSONObject().apply {
            put("model", "gpt-4o-mini")
            put("temperature", 0.4)
            put("messages", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("content", prompt)
            }))
        }.toString()
        val resp = JSONObject(postJson("https://api.openai.com/v1/chat/completions", mapOf("Authorization" to "Bearer $key"), body))
        if (resp.has("error")) throw Exception(resp.getJSONObject("error").getString("message"))
        return resp.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
    }

    private fun callClaude(key: String, prompt: String): String {
        val body = JSONObject().apply {
            put("model", "claude-3-5-haiku-latest")
            put("max_tokens", 1024)
            put("messages", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("content", prompt)
            }))
        }.toString()
        val resp = JSONObject(
            postJson(
                "https://api.anthropic.com/v1/messages",
                mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01"),
                body
            )
        )
        if (resp.has("error")) throw Exception(resp.getJSONObject("error").getString("message"))
        return resp.getJSONArray("content").getJSONObject(0).getString("text")
    }
}
