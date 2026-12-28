package uk.nathanwhite.betasapiens.data.remote

import java.net.URLDecoder
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EcoleDirecteWireContractTest {
    @Test fun loginUsesThePublishedProtocolVersionForBothRequests() = runBlocking {
        val seen = mutableListOf<String>()
        val auth = EcoleDirecteAuthenticator(EdTransport { req ->
            seen.add(req.url)
            if (req.method == "GET") EdResponse(200, mapOf("Set-Cookie" to listOf("GTK=fixture-gtk; Path=/; Secure")), "")
            else EdResponse(200, mapOf("X-Code" to listOf("505")), """{"code":505}""")
        })
        auth.start("fixture", "fictif".toCharArray(), null)
        assertEquals(listOf(
            "https://api.ecoledirecte.com/v3/login.awp?gtk=1&v=4.104.7",
            "https://api.ecoledirecte.com/v3/login.awp?v=4.104.7",
        ), seen)
    }

    @Test fun formUsesTheOfficialDataEnvelopeWithoutChangingSpecialCharacters() {
        val literal = " a+é&=%2B🙂 "
        val source = JSONObject().put("motdepasse", literal).put("fa", JSONArray().put(JSONObject().put("cv", "%+&")))
        val raw = EcoleDirecteProtocol.form(source)
        assertTrue(raw.startsWith("data={"))
        val wire = JSONObject(raw.removePrefix("data="))
        assertEquals(" a%2Bé%26=%252B🙂 ", wire.getString("motdepasse"))
        assertEquals("%25%2B%26", wire.getJSONArray("fa").getJSONObject(0).getString("cv"))
        val decoded = JSONObject(URLDecoder.decode(raw.removePrefix("data="), "UTF-8"))
        assertEquals(literal, decoded.getString("motdepasse"))
        assertEquals("%+&", decoded.getJSONArray("fa").getJSONObject(0).getString("cv"))
        assertEquals(literal, source.getString("motdepasse"))
    }

    @Test fun officialVerificationHeaderTakesPriorityWithoutResubmittingCredentials() = runBlocking {
        val seen = mutableListOf<EdRequest>()
        val auth = EcoleDirecteAuthenticator(EdTransport { req ->
            seen.add(req)
            when {
                req.method == "GET" -> EdResponse(200, mapOf("Set-Cookie" to listOf("GTK=fixture-gtk; Path=/; Secure")), "")
                req.url.contains("/login.awp?") -> EdResponse(200, mapOf("X-Code" to listOf("250"), "2FA-Token" to listOf("fixture-verification")), """{"code":505,"data":{}}""")
                else -> EdResponse(200, mapOf("X-Code" to listOf("200")), """{"data":{"question":"UXVlc3Rpb24=","propositions":["Q2hvaXg="]}}""")
            }
        })
        val result = auth.start("fixture", "fictif".toCharArray(), null)
        assertTrue(result is EcoleDirecteAuthenticator.Step.Challenge)
        assertEquals(1, seen.count { it.method == "POST" && it.url.contains("/login.awp?") })
        assertEquals(3, seen.size)
    }
}
