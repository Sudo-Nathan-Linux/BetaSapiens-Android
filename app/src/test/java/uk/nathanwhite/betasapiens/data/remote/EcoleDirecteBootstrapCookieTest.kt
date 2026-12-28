package uk.nathanwhite.betasapiens.data.remote

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class EcoleDirecteBootstrapCookieTest {
    // Synthetic names/values from the shape of an anonymous bootstrap, never real cookies.
    private val companionName = "28a1".repeat(56)
    private val gtk = "fixture-gtk-local"
    private val cookieAttributes = "; Domain=ecoledirecte.com; Path=/; Secure"

    @Test fun loginReachesVerificationWhenBothProviderCookiesAreReturnedUnchanged() = runBlocking {
        var submissions = 0
        val authenticator = EcoleDirecteAuthenticator(EdTransport { request ->
            when {
                request.method == "GET" -> EdResponse(200, mapOf("Set-Cookie" to listOf(
                    "GTK=$gtk$cookieAttributes",
                    "$companionName=$gtk$cookieAttributes; HttpOnly",
                )), "")
                request.url.contains("/login.awp?") -> {
                    submissions += 1
                    val cookies = request.headers["Cookie"].orEmpty().split("; ").toSet()
                    if (request.headers["X-GTK"] == gtk && cookies == setOf("GTK=$gtk", "$companionName=$gtk")) {
                        EdResponse(200, mapOf("X-Code" to listOf("250"), "2FA-Token" to listOf("synthetic-factor")), "{}")
                    } else {
                        EdResponse(200, mapOf("X-Code" to listOf("505")), "{}")
                    }
                }
                else -> EdResponse(200, mapOf("X-Code" to listOf("200")),
                    """{"data":{"question":"UXVlc3Rpb24=","propositions":["Q2hvaXg="]}}""")
            }
        })
        val step = authenticator.start("fixture", "fictif".toCharArray(), null)
        try {
            assertTrue("Expected verification, got $step", step is EcoleDirecteAuthenticator.Step.Challenge)
            assertEquals(1, submissions)
        } finally {
            authenticator.cancelAll()
        }
    }

    @Test fun cookieLimitsStillRejectOversizedAndForeignDomainCookies() {
        val jar = AttemptCookieJar()
        jar.absorb(EcoleDirecteProtocol.loginUrl(gtk = true), EdResponse(200, mapOf("Set-Cookie" to listOf(
            "GTK=$gtk$cookieAttributes",
            "${"q".repeat(513)}=fixture$cookieAttributes",
            "${"a".repeat(224)}=fixture; Domain=invalid.example; Path=/; Secure",
            "bad name=fixture$cookieAttributes",
            "${"b".repeat(224)}=${"c".repeat(4096)}$cookieAttributes",
        )), ""))
        assertEquals("GTK=$gtk", jar.header())
    }
}
