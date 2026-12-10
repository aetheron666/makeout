package com.makeout.app.domain.usecase

/**
 * Client-side mirror of the server's prompt-answer rules.
 *
 * The server remains authoritative (set_profile_prompts re-validates every
 * answer). This exists so the UI can show an honest counter and disable Save
 * before a request is made.
 */
object PromptRules {
    const val MIN_LENGTH = 3
    const val MAX_LENGTH = 300
    const val MAX_PROMPTS = 3

    /** @return null when valid, otherwise member-facing copy. */
    fun validate(answer: String): String? {
        val trimmed = answer.trim()
        return when {
            trimmed.isEmpty() -> "Write something before saving."
            trimmed.length < MIN_LENGTH -> "Write at least $MIN_LENGTH characters."
            answer.length > MAX_LENGTH -> "Keep it to $MAX_LENGTH characters."
            containsContactDetails(trimmed) ->
                "Phone numbers, emails and links can't be shown on your profile."
            containsBlockedLanguage(trimmed) -> "That wording isn't allowed. Try rephrasing."
            else -> null
        }
    }

    fun canSubmit(answers: List<com.makeout.app.domain.model.PromptDraft>): Boolean =
        answers.isNotEmpty() &&
            answers.size <= MAX_PROMPTS &&
            answers.all { validate(it.answer) == null }

    fun containsContactDetails(text: String): Boolean {
        val email = Regex("[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}", RegexOption.IGNORE_CASE)
        val phone = Regex("\\+?[0-9][0-9 ()-]{7,}")
        val link = Regex("(https?://|www\\.)", RegexOption.IGNORE_CASE)
        return email.containsMatchIn(text) || phone.containsMatchIn(text) || link.containsMatchIn(text)
    }

    private val blocked = Regex(
        "\\b(fuck|fucking|shit|bitch|bastard|asshole|cunt|porn|slut|whore|nigger|faggot)\\b",
        RegexOption.IGNORE_CASE,
    )

    fun containsBlockedLanguage(text: String): Boolean = blocked.containsMatchIn(text)
}
