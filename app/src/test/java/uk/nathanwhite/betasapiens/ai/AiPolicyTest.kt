package uk.nathanwhite.betasapiens.ai

import org.junit.Assert.*
import org.junit.Test

class AiPolicyTest {
    @Test fun providerDefaultsAndFallbackAreStable() {
        assertEquals(AiProvider.OPENROUTER, AiProvider.fromKey("unknown"))
        assertTrue(AiProvider.GEMINI.defaultModel.startsWith("gemini"))
        assertEquals(4, AiProvider.entries.size)
    }

    @Test fun disabledOrMissingKeyNeverRuns() {
        val encrypted = AiSettings(enabled = false, encryptedApiKey = "ciphertext")
        assertFalse(AiPolicy.canRun(encrypted, "secret"))
        assertFalse(AiPolicy.canRun(AiSettings(enabled = true), "secret"))
        assertTrue(AiPolicy.canRun(AiSettings(enabled = true, encryptedApiKey = "ciphertext"), "secret"))
    }
}
