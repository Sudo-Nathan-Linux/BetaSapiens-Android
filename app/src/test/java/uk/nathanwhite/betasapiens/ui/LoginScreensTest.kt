package uk.nathanwhite.betasapiens.ui

import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginScreensTest {
    @Test
    fun `password visibility selects the expected transformation`() {
        assertSame(VisualTransformation.None, passwordTransformation(visible = true))
        assertTrue(passwordTransformation(visible = false) is PasswordVisualTransformation)
    }

    @Test
    fun `the verification headline shows EcoleDirecte's own question verbatim`() {
        val question = "Quel est le prénom de ton professeur principal ?"
        assertEquals(question, challengeQuestionText(question))
        assertTrue(challengeQuestionIsAuthentic(question))
    }

    @Test
    fun `compact screens get tighter auth padding, regular screens keep the original one`() {
        assertEquals(AuthPagePadding(outer = 12, card = 16), authPagePadding(320))
        assertEquals(AuthPagePadding(outer = 12, card = 16), authPagePadding(359))
        assertEquals(AuthPagePadding(outer = 24, card = 24), authPagePadding(360))
        assertEquals(AuthPagePadding(outer = 24, card = 24), authPagePadding(600))
    }

    @Test
    fun `a missing question is reported as missing, never replaced by an invented one`() {
        assertFalse(challengeQuestionIsAuthentic("   "))
        val fallback = challengeQuestionText("   ")
        assertTrue(fallback.contains("n’a pas transmis"))
        // The fallback states a fact about the payload; it must not read like a school question.
        assertFalse(fallback.trimEnd().endsWith("?"))
    }
}
