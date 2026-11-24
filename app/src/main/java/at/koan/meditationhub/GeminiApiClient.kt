package at.koan.meditationhub

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class GeminiApiClient {
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    interface Callback {
        fun onSuccess(resultText: String)
        fun onError(errorMessage: String)
    }

    fun modifyText(apiKey: String, currentText: String, userPrompt: String, callback: Callback) {
        executor.execute {
            try {
                val fullPrompt = buildString {
                    append("You are an assistant for meditation and mindfulness chants. ")
                    append("Modify the provided chant text following the instruction. Return ONLY the modified chant text, without conversational filler or Markdown code fences.\n\n")
                    append("Instruction: ").append(userPrompt).append("\n\n")
                    if (currentText.isNotBlank()) {
                        append("Original Chant Text:\n").append(currentText)
                    }
                }

                val modelNames = discoverModels(apiKey)
                var responseText: String? = null
                var lastError: String? = null

                for (model in modelNames) {
                    try {
                        responseText = callGemini(model, apiKey, fullPrompt)
                        if (responseText.isNotBlank()) {
                            break
                        }
                    } catch (e: GeminiException) {
                        lastError = e.message
                    }
                }

                val finalResult = responseText
                val errorMsg = lastError
                mainHandler.post {
                    if (!finalResult.isNullOrBlank()) {
                        callback.onSuccess(finalResult.trim())
                    } else {
                        callback.onError(errorMsg ?: "Failed to generate text with AI.")
                    }
                }
            } catch (e: Exception) {
                val msg = e.message ?: "Unknown error"
                mainHandler.post {
                    callback.onError("AI request failed: $msg")
                }
            }
        }
    }

    private fun discoverModels(apiKey: String): List<String> {
        val discovered = mutableListOf<String>()
        try {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models?key=$apiKey")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.setRequestProperty("x-goog-api-key", apiKey)
            conn.connectTimeout = 10000
            conn.readTimeout = 10000
            if (conn.responseCode in 200..299) {
                val reader = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8"))
                val sb = StringBuilder()
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    sb.append(line)
                }
                reader.close()
                val root = JSONObject(sb.toString())
                val modelsArray = root.optJSONArray("models")
                if (modelsArray != null) {
                    for (i in 0 until modelsArray.length()) {
                        val m = modelsArray.getJSONObject(i)
                        val rawName = m.optString("name", "")
                        val name = if (rawName.startsWith("models/")) rawName.substring(7) else rawName
                        val methods = m.optJSONArray("supportedGenerationMethods")
                        var supportsGenerate = false
                        if (methods != null) {
                            for (j in 0 until methods.length()) {
                                if ("generateContent" == methods.optString(j)) {
                                    supportsGenerate = true
                                    break
                                }
                            }
                        }
                        if (supportsGenerate && name.contains("flash", ignoreCase = true) &&
                            !name.contains("preview", ignoreCase = true) && !name.contains("pro", ignoreCase = true)
                        ) {
                            discovered.add(name)
                        }
                    }
                }
            }
        } catch (ignored: Exception) {
        }
        val defaults = listOf("gemini-2.0-flash", "gemini-1.5-flash", "gemini-1.5-flash-8b")
        val combined = mutableListOf<String>()
        for (item in discovered) {
            if (!combined.contains(item)) combined.add(item)
        }
        for (item in defaults) {
            if (!combined.contains(item)) combined.add(item)
        }
        return combined
    }

    @Throws(GeminiException::class)
    private fun callGemini(modelName: String, apiKey: String, promptText: String): String {
        val urlString = "https://generativelanguage.googleapis.com/v1beta/models/$modelName:generateContent?key=$apiKey"
        val url = URL(urlString)
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        conn.setRequestProperty("x-goog-api-key", apiKey)
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        conn.doOutput = true

        val jsonBody = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().apply {
                    put("text", promptText)
                }))
            }))
        }

        OutputStreamWriter(conn.outputStream, "UTF-8").use { writer ->
            writer.write(jsonBody.toString())
            writer.flush()
        }

        val code = conn.responseCode
        if (code in 200..299) {
            val reader = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8"))
            val response = StringBuilder()
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                response.append(line)
            }
            reader.close()
            val text = parseGeminiResponse(response.toString())
            if (!text.isNullOrBlank()) {
                return text
            }
            throw GeminiException("AI returned no text content.")
        } else if (code == 401 || code == 403) {
            throw GeminiException("Invalid or unauthorized Gemini API key.")
        } else if (code == 404) {
            throw GeminiException("Model $modelName not found (HTTP 404).")
        } else if (code == 429) {
            throw GeminiException("Gemini quota/rate limit exceeded. Try again later.")
        } else if (code >= 500) {
            throw GeminiException("Gemini AI service temporarily unavailable.")
        } else {
            throw GeminiException("Gemini API error (HTTP $code).")
        }
    }

    companion object {
        fun parseGeminiResponse(jsonString: String): String? {
            try {
                val root = JSONObject(jsonString)
                val candidates = root.optJSONArray("candidates")
                if (candidates != null && candidates.length() > 0) {
                    val candidate = candidates.getJSONObject(0)
                    val content = candidate.optJSONObject("content")
                    if (content != null) {
                        val parts = content.optJSONArray("parts")
                        if (parts != null && parts.length() > 0) {
                            return parts.getJSONObject(0).optString("text", "")
                        }
                    }
                }
            } catch (ignored: Throwable) {
                val marker = "\"text\":"
                val idx = jsonString.indexOf(marker)
                if (idx != -1) {
                    val startQuote = jsonString.indexOf("\"", idx + marker.length)
                    if (startQuote != -1) {
                        val endQuote = jsonString.indexOf("\"", startQuote + 1)
                        if (endQuote != -1) {
                            return jsonString.substring(startQuote + 1, endQuote)
                        }
                    }
                }
            }
            return null
        }
    }

    class GeminiException(message: String) : Exception(message)
}
