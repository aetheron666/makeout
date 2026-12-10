package com.makeout.app.domain.model

/**
 * Canonical handling of interest identifiers.
 *
 * The live catalogue (`list_interests`) uses UUID primary keys. The bundled
 * offline copy (`assets/interests.json`) is keyed by human-readable slugs.
 * `complete_onboarding` casts every element of `interest_ids` to `uuid`, so a
 * selection made from the offline copy must be translated back to the server
 * UUID before it is sent.
 *
 * Keeping that translation in one pure object means the ViewModel and the
 * repository cannot drift apart, and it is directly testable on the JVM.
 */
object InterestIds {

    private val uuidPattern = Regex(
        "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$",
    )

    /** Result of translating a selection for the server RPC. */
    data class ServerResolution(
        /** Canonical UUIDs, de-duplicated, ready for `interest_ids`. */
        val ids: Set<String>,
        /** Keys that could not be mapped to a UUID (usually offline slugs). */
        val unresolved: Set<String>,
    )

    fun isUuid(value: String): Boolean = uuidPattern.matches(value)

    /**
     * Maps selected keys (UUIDs and/or offline slugs) to server UUIDs.
     *
     * A key resolves when it is already a UUID, when it matches a catalogue
     * `id`, or when it matches a catalogue `slug` whose entry carries a UUID.
     * The bundled catalogue's entries carry slugs as ids, so they are reported
     * as [ServerResolution.unresolved] until the live catalogue has loaded.
     */
    fun canonicalForServer(selected: Set<String>, catalog: List<Interest>): ServerResolution {
        if (selected.isEmpty()) return ServerResolution(emptySet(), emptySet())

        val byId = catalog.associateBy { it.id }
        val bySlug = catalog.associateBy { it.slug }
        val ids = LinkedHashSet<String>(selected.size)
        val unresolved = LinkedHashSet<String>()

        selected.forEach { key ->
            val match = byId[key] ?: bySlug[key]
            val candidate = match?.id
            when {
                candidate != null && isUuid(candidate) -> ids += candidate
                isUuid(key) -> ids += key
                else -> unresolved += key
            }
        }
        return ServerResolution(ids, unresolved)
    }

    /**
     * Rewrites selection keys onto the ids of the current catalogue.
     *
     * If the user picked while the offline (slug-keyed) catalogue was showing
     * and the live catalogue then arrives, the same choices must keep their
     * selected appearance. Unknown keys are preserved so submit can report
     * them instead of silently losing a choice.
     */
    fun remap(selected: Set<String>, catalog: List<Interest>): Set<String> {
        if (selected.isEmpty() || catalog.isEmpty()) return selected
        val byId = catalog.associateBy { it.id }
        val bySlug = catalog.associateBy { it.slug }
        return selected.mapTo(LinkedHashSet(selected.size)) { key ->
            byId[key]?.id ?: bySlug[key]?.id ?: key
        }
    }

    /** Convenience for diagnostics; returns null for non-UUID input. */
    fun canonicalOrNull(value: String): String? = value.takeIf(::isUuid)?.lowercase()
}

