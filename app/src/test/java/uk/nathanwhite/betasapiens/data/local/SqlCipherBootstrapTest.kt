package uk.nathanwhite.betasapiens.data.local

import org.junit.Assert.assertEquals
import org.junit.Test

class SqlCipherBootstrapTest {
    @Test
    fun `loads the native sqlcipher core before database access`() {
        val loaded = mutableListOf<String>()

        SqlCipherBootstrap.loadWith { loaded += it }

        assertEquals(listOf("sqlcipher"), loaded)
    }
}
