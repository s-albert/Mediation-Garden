package at.koan.meditationgarden

import org.junit.Assert.*
import org.junit.Test

class SecureKeyStoreTest {

    @Test
    fun validKeyPreserved() {
        val input = "AIzaSyD1234567890"
        val result = SecureKeyStore.cleanAndValidateKey(input)
        assertEquals("AIzaSyD1234567890", result)
    }

    @Test
    fun bomAndZeroWidthCharactersRemoved() {
        val input = "\uFEFF'AIzaSyD1234567890'\u200B"
        val result = SecureKeyStore.cleanAndValidateKey(input)
        assertEquals("AIzaSyD1234567890", result)
    }

    @Test
    fun doubleQuotesStripped() {
        val input = "\"AIzaSyD1234567890\""
        val result = SecureKeyStore.cleanAndValidateKey(input)
        assertEquals("AIzaSyD1234567890", result)
    }

    @Test
    fun singleQuotesStripped() {
        val input = "'AIzaSyD1234567890'"
        val result = SecureKeyStore.cleanAndValidateKey(input)
        assertEquals("AIzaSyD1234567890", result)
    }

    @Test(expected = IllegalArgumentException::class)
    fun emptyKeyRejected() {
        SecureKeyStore.cleanAndValidateKey("   ")
    }

    @Test(expected = IllegalArgumentException::class)
    fun keyWithSpacesRejected() {
        SecureKeyStore.cleanAndValidateKey("AIzaSyD 1234567890")
    }

    @Test(expected = IllegalArgumentException::class)
    fun keyWithNonAsciiRejected() {
        SecureKeyStore.cleanAndValidateKey("AIzaSyD1234567890\u00A9")
    }

    @Test(expected = IllegalArgumentException::class)
    fun keyExceedingMaxLengthRejected() {
        val longKey = "A".repeat(4097)
        SecureKeyStore.cleanAndValidateKey(longKey)
    }
}
