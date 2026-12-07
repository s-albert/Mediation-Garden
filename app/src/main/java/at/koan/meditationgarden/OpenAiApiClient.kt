package at.koan.meditationgarden

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class OpenAiApiClient {
    private val executor = Executors.newSingleThreadExecutor()

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    interface Callback {
        fun onSuccess(resultText: String)
        fun onError(errorMessage: String)
    }

    interface ImageCallback {
        fun onProgress(percent: Int) {}
        fun onSuccess(imageBitmap: Bitmap)
        fun onError(errorMessage: String)
    }

    fun modifyText(apiKey: String, currentText: String, userPrompt: String, callback: Callback) {
        executor.execute {
            try {
                val models = listOf("gpt-4o-mini", "gpt-4o", "gpt-3.5-turbo")
                var responseText: String? = null
                var lastError: String? = null

                for (model in models) {
                    try {
                        responseText = callChatCompletion(model, apiKey, currentText, userPrompt)
                        if (!responseText.isNullOrBlank()) {
                            lastError = null
                            break
                        }
                    } catch (e: OpenAiException) {
                        if (lastError == null || e.message?.contains("404") != true) {
                            lastError = e.message
                        }
                        if (e.isFatal) {
                            break
                        }
                    }
                }

                val finalResult = responseText
                val errorMsg = lastError
                mainHandler.post {
                    if (!finalResult.isNullOrBlank()) {
                        callback.onSuccess(finalResult.trim())
                    } else {
                        callback.onError(errorMsg ?: "Failed to generate text with OpenAI.")
                    }
                }
            } catch (e: Exception) {
                val msg = e.message ?: "Unknown error"
                mainHandler.post {
                    callback.onError("OpenAI request failed: $msg")
                }
            }
        }
    }

    fun generate3dGarden(apiKey: String, inputBitmap: Bitmap, prompt: String, callback: ImageCallback) {
        val startedAt = System.currentTimeMillis()
        val progressTicker = object : Runnable {
            override fun run() {
                val elapsed = System.currentTimeMillis() - startedAt
                val percent = (elapsed * 99L / IMAGE_PROGRESS_ESTIMATE_MS).toInt().coerceIn(1, 99)
                callback.onProgress(percent)
                mainHandler.postDelayed(this, PROGRESS_UPDATE_MS)
            }
        }
        mainHandler.post(progressTicker)

        executor.execute {
            try {
                val discoveredImageModel = discoverImageModel(apiKey)
                val models = listOfNotNull(discoveredImageModel, "dall-e-2").distinct()
                var resultBitmap: Bitmap? = null
                var lastError: String? = null

                for (model in models) {
                    try {
                        resultBitmap = callImageGeneration(model, apiKey, inputBitmap, prompt)
                        lastError = null
                        break
                    } catch (e: OpenAiException) {
                        lastError = e.message
                        if (e.isFatal) {
                            break
                        }
                    }
                }

                val finalBmp = resultBitmap
                val errorMsg = lastError
                mainHandler.post {
                    mainHandler.removeCallbacks(progressTicker)
                    if (finalBmp != null) {
                        callback.onProgress(100)
                        callback.onSuccess(finalBmp)
                    } else {
                        callback.onError(errorMsg ?: "Failed to generate 3D Zen Garden picture with OpenAI.")
                    }
                }
            } catch (e: Exception) {
                val msg = e.message ?: "Unknown error"
                mainHandler.post {
                    mainHandler.removeCallbacks(progressTicker)
                    callback.onError("OpenAI request failed: $msg")
                }
            }
        }
    }

    private fun discoverImageModel(apiKey: String): String? {
        return try {
            val conn = (URL("https://api.openai.com/v1/models").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer $apiKey")
                connectTimeout = 15000
                readTimeout = 30000
            }
            val code = conn.responseCode
            if (code !in 200..299) return null
            val response = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val data = JSONObject(response).optJSONArray("data") ?: return null
            (0 until data.length())
                .map { data.optJSONObject(it)?.optString("id").orEmpty() }
                .firstOrNull { it.contains("image", ignoreCase = true) }
        } catch (_: Exception) {
            null
        }
    }

    @Throws(OpenAiException::class)
    private fun callChatCompletion(modelName: String, apiKey: String, currentText: String, userPrompt: String): String {
        val url = URL("https://api.openai.com/v1/chat/completions")
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        conn.setRequestProperty("Authorization", "Bearer $apiKey")
        conn.connectTimeout = 8000
        conn.readTimeout = 15000
        conn.doOutput = true

        val systemContent = "You are an assistant for meditation and mindfulness chants. Modify the provided chant text following the instruction. Return ONLY the modified chant text, without conversational filler or Markdown code fences."
        val userContent = buildString {
            append("Instruction: ").append(userPrompt)
            if (currentText.isNotBlank()) {
                append("\n\nOriginal Chant Text:\n").append(currentText)
            }
        }

        val jsonBody = JSONObject().apply {
            put("model", modelName)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", systemContent)
                })
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", userContent)
                })
            })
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
            val text = parseOpenAiChatResponse(response.toString())
            if (!text.isNullOrBlank()) {
                return text
            }
            throw OpenAiException("OpenAI returned no text content.")
        } else {
            val errBody = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            val detail = parseOpenAiError(errBody)
            val msg = if (!detail.isNullOrBlank()) detail else "OpenAI API error (HTTP $code)."
            val isQuotaKeyErr = detail?.contains("quota", ignoreCase = true) == true ||
                    detail?.contains("key", ignoreCase = true) == true ||
                    detail?.contains("billing", ignoreCase = true) == true
            val isFatal = code == 401 || code == 403 || code == 429 || (code == 400 && isQuotaKeyErr)
            throw OpenAiException(msg, isFatal = isFatal)
        }
    }

    @Throws(OpenAiException::class)
    private fun callImageGeneration(
        modelName: String,
        apiKey: String,
        inputBitmap: Bitmap,
        promptText: String
    ): Bitmap {
        var lastErr: String? = null
        var isFatal = false
        for (includeFormat in listOf(true, false)) {
            try {
                return executeImageEditRequest(modelName, apiKey, inputBitmap, promptText, includeFormat)
            } catch (e: OpenAiException) {
                lastErr = e.message
                isFatal = e.isFatal
                if (e.isFatal) {
                    break
                }
            }
        }
        throw OpenAiException(lastErr ?: "Failed to generate image with OpenAI model $modelName", isFatal = isFatal)
    }

    @Throws(OpenAiException::class)
    private fun executeImageEditRequest(
        modelName: String,
        apiKey: String,
        inputBitmap: Bitmap,
        promptText: String,
        includeFormat: Boolean
    ): Bitmap {
        val url = URL("https://api.openai.com/v1/images/edits")
        val conn = url.openConnection() as HttpURLConnection
        val boundary = "----MeditationGarden${System.currentTimeMillis()}"
        conn.requestMethod = "POST"
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        conn.setRequestProperty("Authorization", "Bearer $apiKey")
        conn.connectTimeout = 15000
        conn.readTimeout = 180000
        conn.doOutput = true

        val imageBytes = ByteArrayOutputStream().use { output ->
            inputBitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            output.toByteArray()
        }
        DataOutputStream(conn.outputStream).use { output ->
            fun field(name: String, value: String) {
                output.writeBytes("--$boundary\r\n")
                output.writeBytes("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
                output.write(value.toByteArray(Charsets.UTF_8))
                output.writeBytes("\r\n")
            }

            field("model", modelName)
            field("prompt", promptText)
            field("n", "1")
            field("size", "1024x1024")
            if (includeFormat) field("response_format", "b64_json")
            output.writeBytes("--$boundary\r\n")
            output.writeBytes("Content-Disposition: form-data; name=\"image\"; filename=\"zen-garden-canvas.png\"\r\n")
            output.writeBytes("Content-Type: image/png\r\n\r\n")
            output.write(imageBytes)
            output.writeBytes("\r\n--$boundary--\r\n")
            output.flush()
        }

        val code = conn.responseCode
        if (code in 200..299) {
            val response = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return parseOpenAiImageResponse(response)
                ?: throw OpenAiException("Failed to decode image from OpenAI response.")
        }

        val errBody = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        val detail = parseOpenAiError(errBody)
        val msg = if (!detail.isNullOrBlank()) detail else "OpenAI image edit error for model $modelName (HTTP $code)."
        val isQuotaKeyErr = detail?.contains("quota", ignoreCase = true) == true ||
                detail?.contains("key", ignoreCase = true) == true ||
                detail?.contains("billing", ignoreCase = true) == true
        val isFatal = code == 401 || code == 403 || code == 429 || (code == 400 && isQuotaKeyErr)
        throw OpenAiException(msg, isFatal = isFatal)
    }

    companion object {
        private const val PROGRESS_UPDATE_MS = 500L
        private const val IMAGE_PROGRESS_ESTIMATE_MS = 30_000L

        fun parseOpenAiError(jsonString: String?): String? {
            if (jsonString.isNullOrBlank()) return null
            try {
                val root = JSONObject(jsonString)
                val errObj = root.optJSONObject("error")
                if (errObj != null) {
                    val msg = errObj.optString("message", "")
                    if (msg.isNotBlank()) return msg
                }
            } catch (ignored: Throwable) {
                val marker = "\"message\":"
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
        fun parseOpenAiChatResponse(jsonString: String): String? {
            try {
                val root = JSONObject(jsonString)
                val choices = root.optJSONArray("choices")
                if (choices != null && choices.length() > 0) {
                    val choice = choices.getJSONObject(0)
                    val message = choice.optJSONObject("message")
                    if (message != null) {
                        val content = message.optString("content", "")
                        if (content.isNotBlank()) {
                            return content
                        }
                    }
                }
            } catch (ignored: Throwable) {
                val marker = "\"content\":"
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

        fun parseOpenAiImageResponse(jsonString: String): Bitmap? {
            try {
                val root = JSONObject(jsonString)
                val data = root.optJSONArray("data")
                if (data != null && data.length() > 0) {
                    val item = data.getJSONObject(0)
                    val b64Str = item.optString("b64_json", "")
                    if (b64Str.isNotBlank()) {
                        val bytes = Base64.decode(b64Str, Base64.DEFAULT)
                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (bmp != null) return bmp
                    }
                    val imageUrl = item.optString("url", "")
                    if (imageUrl.isNotBlank()) {
                        return downloadBitmapFromUrl(imageUrl)
                    }
                }
            } catch (ignored: Throwable) {
                val marker = "\"url\":"
                val idx = jsonString.indexOf(marker)
                if (idx != -1) {
                    val startQuote = jsonString.indexOf("\"", idx + marker.length)
                    if (startQuote != -1) {
                        val endQuote = jsonString.indexOf("\"", startQuote + 1)
                        if (endQuote != -1) {
                            val urlStr = jsonString.substring(startQuote + 1, endQuote)
                            return downloadBitmapFromUrl(urlStr)
                        }
                    }
                }
            }
            return null
        }

        private fun downloadBitmapFromUrl(urlString: String): Bitmap? {
            return try {
                val url = URL(urlString)
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 15000
                conn.readTimeout = 60000
                conn.inputStream.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            } catch (e: Exception) {
                null
            }
        }
    }

    class OpenAiException(message: String, val isFatal: Boolean = false) : Exception(message)
}
