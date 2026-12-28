package uk.nathanwhite.betasapiens.domain

import org.junit.Assert.*
import org.junit.Test

class SessionPolicyTest {
    @Test fun acceptsOnlyTheOfficialHttpsOrigin() {
        assertTrue(SessionPolicy.isAllowedSchoolEndpoint("https://api.ecoledirecte.com/v3/login.awp?v=4.102.1"))
        assertFalse(SessionPolicy.isAllowedSchoolEndpoint("http://api.ecoledirecte.com/v3/login.awp"))
        assertFalse(SessionPolicy.isAllowedSchoolEndpoint("https://gateway.example.invalid/api/betasapiens/"))
        assertFalse(SessionPolicy.isAllowedSchoolEndpoint("https://api.ecoledirecte.com.example.org/v3/login.awp"))
        assertFalse(SessionPolicy.isAllowedSchoolEndpoint("https://user@api.ecoledirecte.com/v3/login.awp"))
        assertFalse(SessionPolicy.isAllowedSchoolEndpoint("https://api.ecoledirecte.com:8443/v3/login.awp"))
        assertFalse(SessionPolicy.isAllowedSchoolEndpoint("http://192.0.2.10:8000/"))
    }

    @Test fun sensitiveValuesAreRedactedFromErrors() {
        val text = SessionPolicy.safeError("password=secret session_id=abc token=xyz accesstoken=qqq")
        assertFalse(text.contains("secret"))
        assertFalse(text.contains("abc"))
        assertFalse(text.contains("xyz"))
        assertFalse(text.contains("qqq"))
    }
}
