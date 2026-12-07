package at.koan.meditationgarden

import android.graphics.Bitmap

class AiApiClient(private val provider: String = SecureKeyStore.PROVIDER_GEMINI) {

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
        if (provider == SecureKeyStore.PROVIDER_OPENAI) {
            val client = OpenAiApiClient()
            client.modifyText(apiKey, currentText, userPrompt, object : OpenAiApiClient.Callback {
                override fun onSuccess(resultText: String) {
                    callback.onSuccess(resultText)
                }

                override fun onError(errorMessage: String) {
                    callback.onError(errorMessage)
                }
            })
        } else {
            val client = GeminiApiClient()
            client.modifyText(apiKey, currentText, userPrompt, object : GeminiApiClient.Callback {
                override fun onSuccess(resultText: String) {
                    callback.onSuccess(resultText)
                }

                override fun onError(errorMessage: String) {
                    callback.onError(errorMessage)
                }
            })
        }
    }

    fun generate3dGarden(apiKey: String, inputBitmap: Bitmap, prompt: String, callback: ImageCallback) {
        if (provider == SecureKeyStore.PROVIDER_OPENAI) {
            val client = OpenAiApiClient()
            client.generate3dGarden(apiKey, inputBitmap, prompt, object : OpenAiApiClient.ImageCallback {
                override fun onProgress(percent: Int) {
                    callback.onProgress(percent)
                }

                override fun onSuccess(imageBitmap: Bitmap) {
                    callback.onSuccess(imageBitmap)
                }

                override fun onError(errorMessage: String) {
                    callback.onError(errorMessage)
                }
            })
        } else {
            val client = GeminiApiClient()
            client.generate3dGarden(apiKey, inputBitmap, prompt, object : GeminiApiClient.ImageCallback {
                override fun onSuccess(imageBitmap: Bitmap) {
                    callback.onSuccess(imageBitmap)
                }

                override fun onError(errorMessage: String) {
                    callback.onError(errorMessage)
                }
            })
        }
    }
}
