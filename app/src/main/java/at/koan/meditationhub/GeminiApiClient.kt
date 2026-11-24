package at.koan.meditationhub

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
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

    interface ImageCallback {
        fun onSuccess(imageBitmap: Bitmap)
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

    fun generate3dGarden(apiKey: String, inputBitmap: Bitmap, prompt: String, callback: ImageCallback) {
        executor.execute {
            try {
                val outputStream = ByteArrayOutputStream()
                inputBitmap.compress(Bitmap.CompressFormat.PNG, 90, outputStream)
                val base64Image = Base64.encodeToString(outputStream.toByteArray(), Base64.NO_WRAP)

                val modelNames = discoverModels(apiKey)
                var resultBitmap: Bitmap? = null
                var lastError: String? = null

                for (model in modelNames) {
                    try {
                        resultBitmap = callGeminiImage(model, apiKey, prompt, base64Image)
                        if (resultBitmap != null) {
                            break
                        }
                    } catch (e: GeminiException) {
                        lastError = e.message
                    }
                }

                val finalBmp = resultBitmap
                val errorMsg = lastError
                mainHandler.post {
                    if (finalBmp != null) {
                        callback.onSuccess(finalBmp)
                    } else {
                        callback.onError(errorMsg ?: "Failed to generate 3D Zen Garden picture.")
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
            conn.connectTimeout = 15000
            conn.readTimeout = 15000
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
                                val method = methods.optString(j)
                                if ("generateContent" == method || "predict" == method) {
                                    supportsGenerate = true
                                    break
                                }
                            }
                        }
                        if (supportsGenerate && name.isNotBlank()) {
                            discovered.add(name)
                        }
                    }
                }
            }
        } catch (ignored: Exception) {
        }

        discovered.sortWith { a, b ->
            val scoreA = modelScore(a)
            val scoreB = modelScore(b)
            scoreB.compareTo(scoreA)
        }

        if (discovered.isEmpty()) {
            return listOf("gemini-2.0-flash-exp", "gemini-1.5-flash", "imagen-3.0-generate-002", "gemini-1.5-flash-latest")
        }
        return discovered
    }

    private fun modelScore(name: String): Int {
        var score = 0
        val lower = name.lowercase()
        if (lower.contains("imagen")) score += 200
        if (lower.contains("flash")) score += 100
        if (lower.contains("2.0")) score += 50
        if (lower.contains("1.5")) score += 30
        if (lower.contains("exp") || lower.contains("latest")) score += 10
        if (lower.contains("pro")) score += 5
        return score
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

    @Throws(GeminiException::class)
    private fun callGeminiImage(modelName: String, apiKey: String, promptText: String, base64Image: String): Bitmap {
        var lastErr: String? = null
        for (useConfig in listOf(true, false)) {
            try {
                return executeImageRequest(modelName, apiKey, promptText, base64Image, useConfig)
            } catch (e: GeminiException) {
                lastErr = e.message
                if (e.message?.contains("404") == true) {
                    throw e
                }
            }
        }
        throw GeminiException(lastErr ?: "Failed to generate image with model $modelName")
    }

    @Throws(GeminiException::class)
    private fun executeImageRequest(
        modelName: String,
        apiKey: String,
        promptText: String,
        base64Image: String,
        useConfig: Boolean
    ): Bitmap {
        val isImagen = modelName.startsWith("imagen")
        val endpoint = if (isImagen) "predict" else "generateContent"
        val urlString = "https://generativelanguage.googleapis.com/v1beta/models/$modelName:$endpoint?key=$apiKey"
        val url = URL(urlString)
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        conn.setRequestProperty("x-goog-api-key", apiKey)
        conn.connectTimeout = 30000
        conn.readTimeout = 60000
        conn.doOutput = true

        val jsonBody = if (isImagen) {
            JSONObject().apply {
                put("instances", JSONArray().put(JSONObject().apply {
                    put("prompt", promptText)
                    put("image", JSONObject().apply {
                        put("bytesBase64Encoded", base64Image)
                    })
                }))
                put("parameters", JSONObject().apply {
                    put("sampleCount", 1)
                })
            }
        } else {
            JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().put("text", promptText))
                        put(JSONObject().put("inlineData", JSONObject().apply {
                            put("mimeType", "image/png")
                            put("data", base64Image)
                        }))
                    })
                }))
                if (useConfig) {
                    put("generationConfig", JSONObject().apply {
                        put("responseModalities", JSONArray().put("IMAGE").put("TEXT"))
                    })
                }
            }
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

            val responseStr = response.toString()
            val parsedBmp = parseImageFromResponse(responseStr)
            if (parsedBmp != null) {
                return parsedBmp
            }
            throw GeminiException("Model $modelName responded with text instead of a 3D picture.")
        } else if (code == 401 || code == 403) {
            throw GeminiException("Invalid or unauthorized Gemini API key.")
        } else if (code == 404) {
            throw GeminiException("Model $modelName not found (HTTP 404).")
        } else if (code == 429) {
            throw GeminiException("Gemini quota/rate limit exceeded. Try again later.")
        } else if (code >= 500) {
            throw GeminiException("Gemini AI service temporarily unavailable.")
        } else {
            throw GeminiException("Gemini API error for model $modelName (HTTP $code).")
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

        fun parseImageFromResponse(jsonString: String): Bitmap? {
            try {
                val root = JSONObject(jsonString)

                // 1. Gemini candidates -> content -> parts -> inlineData
                val candidates = root.optJSONArray("candidates")
                if (candidates != null && candidates.length() > 0) {
                    val candidate = candidates.getJSONObject(0)
                    val content = candidate.optJSONObject("content")
                    if (content != null) {
                        val parts = content.optJSONArray("parts")
                        if (parts != null) {
                            for (i in 0 until parts.length()) {
                                val part = parts.getJSONObject(i)
                                val inlineData = part.optJSONObject("inlineData")
                                if (inlineData != null) {
                                    val dataStr = inlineData.optString("data", "")
                                    if (dataStr.isNotBlank()) {
                                        val bytes = Base64.decode(dataStr, Base64.DEFAULT)
                                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                        if (bmp != null) return bmp
                                    }
                                }
                                val textStr = part.optString("text", "")
                                if (textStr.contains("data:image/") && textStr.contains("base64,")) {
                                    val startIdx = textStr.indexOf("base64,") + 7
                                    val endIdx = textStr.indexOf("\"", startIdx).let { if (it == -1) textStr.indexOf(")", startIdx) else it }.let { if (it == -1) textStr.length else it }
                                    val base64Str = textStr.substring(startIdx, endIdx).trim()
                                    val bytes = Base64.decode(base64Str, Base64.DEFAULT)
                                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                    if (bmp != null) return bmp
                                }
                            }
                        }
                    }
                }

                // 2. Imagen predictions -> bytesBase64Encoded
                val predictions = root.optJSONArray("predictions")
                if (predictions != null && predictions.length() > 0) {
                    for (i in 0 until predictions.length()) {
                        val pred = predictions.getJSONObject(i)
                        val bytesStr = pred.optString("bytesBase64Encoded", "")
                        if (bytesStr.isNotBlank()) {
                            val bytes = Base64.decode(bytesStr, Base64.DEFAULT)
                            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            if (bmp != null) return bmp
                        }
                    }
                }
            } catch (ignored: Throwable) {
            }
            return null
        }
    }

    class GeminiException(message: String) : Exception(message)
}
