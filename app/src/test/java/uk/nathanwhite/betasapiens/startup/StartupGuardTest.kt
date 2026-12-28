package uk.nathanwhite.betasapiens.startup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupGuardTest {
    @Test
    fun `native linkage failure becomes a visible startup failure instead of killing the process`() {
        val result = StartupGuard.capture<String> { throw UnsatisfiedLinkError("sqlcipher unavailable") }

        assertTrue(result is StartupDependency.Failed)
    }

    @Test
    fun `healthy startup dependency remains available`() {
        val result = StartupGuard.capture { "ready" }

        assertEquals("ready", (result as StartupDependency.Ready).value)
    }
}