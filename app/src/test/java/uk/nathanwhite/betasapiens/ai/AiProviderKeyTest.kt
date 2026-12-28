package uk.nathanwhite.betasapiens.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AiProviderKeyTest {
    private val envelope = "synthetic-encrypted-envelope"

    @Test fun `an existing key is read only for its recorded provider`() {
        AiProvider.entries.forEach { owner ->
            AiProvider.entries.forEach { selected ->
                assertEquals(if (owner == selected) envelope else null, AiPolicy.boundKey(selected, owner.key, envelope))
            }
        }
    }

    @Test fun `unbound legacy keys and empty envelopes are never eligible`() {
        AiProvider.entries.forEach { selected ->
            assertNull(AiPolicy.boundKey(selected, null, envelope))
            assertNull(AiPolicy.boundKey(selected, "unknown", envelope))
            assertNull(AiPolicy.boundKey(selected, selected.key, " "))
            assertNull(AiPolicy.boundKey(selected, selected.key, null))
        }
    }
}
