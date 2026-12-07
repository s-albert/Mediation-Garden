package at.koan.meditationgarden

import org.junit.Assert.*
import org.junit.Test

class OpenAiApiClientTest {

    @Test
    fun chatResponseParsing() {
        val jsonString = """
            {
              "choices": [
                {
                  "message": {
                    "content": "Peaceful chant text modified by OpenAI."
                  }
                }
              ]
            }
        """.trimIndent()

        val parsedText = OpenAiApiClient.parseOpenAiChatResponse(jsonString)
        assertEquals("Peaceful chant text modified by OpenAI.", parsedText)
    }

    @Test
    fun invalidChatResponseHandling() {
        val jsonString = """{"error": "Invalid API key"}"""
        val parsedText = OpenAiApiClient.parseOpenAiChatResponse(jsonString)
        assertNull(parsedText)
    }

    @Test
    fun errorResponseParsing() {
        val jsonError = """
            {
              "error": {
                "message": "You exceeded your current quota, please check your plan and billing details.",
                "type": "insufficient_quota",
                "param": null,
                "code": "insufficient_quota"
              }
            }
        """.trimIndent()

        val parsedMsg = OpenAiApiClient.parseOpenAiError(jsonError)
        assertEquals("You exceeded your current quota, please check your plan and billing details.", parsedMsg)
    }
}
