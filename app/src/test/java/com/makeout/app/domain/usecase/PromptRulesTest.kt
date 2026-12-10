package com.makeout.app.domain.usecase

import com.makeout.app.domain.model.ProfilePrompt
import com.makeout.app.domain.model.PromptCategory
import com.makeout.app.domain.model.PromptDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptRulesTest {

    private val prompt = ProfilePrompt(
        key = "ideal_first_date",
        category = PromptCategory.DATING,
        text = "My ideal first date is...",
    )

    @Test
    fun `a meaningful answer is accepted`() {
        assertNull(PromptRules.validate("A quiet cafe and a long walk."))
    }

    @Test
    fun `empty and whitespace-only answers are rejected`() {
        assertNotNull(PromptRules.validate(""))
        assertNotNull(PromptRules.validate("   "))
    }

    @Test
    fun `answers shorter than the minimum are rejected`() {
        assertNotNull(PromptRules.validate("hi"))
    }

    @Test
    fun `the maximum length is inclusive at 300 characters`() {
        assertNull(PromptRules.validate("a".repeat(PromptRules.MAX_LENGTH)))
        assertNotNull(PromptRules.validate("a".repeat(PromptRules.MAX_LENGTH + 1)))
    }

    @Test
    fun `public contact details are blocked`() {
        assertNotNull(PromptRules.validate("Message me on 9876543210"))
        assertNotNull(PromptRules.validate("Email me at someone@example.com"))
        assertNotNull(PromptRules.validate("See https://example.com"))
    }

    @Test
    fun `abusive wording is blocked`() {
        assertNotNull(PromptRules.validate("This is shit"))
    }

    @Test
    fun `a single completed prompt satisfies submission`() {
        assertTrue(PromptRules.canSubmit(listOf(PromptDraft(prompt, "Good coffee and better conversation."))))
    }

    @Test
    fun `an invalid answer blocks submission`() {
        assertFalse(PromptRules.canSubmit(listOf(PromptDraft(prompt, "x"))))
        assertFalse(PromptRules.canSubmit(emptyList()))
    }

    @Test
    fun `the server and client share the same maximum prompt count`() {
        assertEquals(3, PromptRules.MAX_PROMPTS)
    }
}
