package com.makeout.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bundled catalogue is keyed by slug, the live catalogue by UUID. These
 * tests pin the translation rules that keep interest selection working across
 * a live-catalogue refresh and that stop a slug from reaching
 * `complete_onboarding` (which casts `interest_ids` to `uuid`).
 */
class InterestIdsTest {

    private val uuidCoffee = "11111111-1111-4111-8111-111111111111"
    private val uuidTea = "22222222-2222-4222-8222-222222222222"
    private val uuidBeer = "33333333-3333-4333-8333-333333333333"

    private fun liveCatalog() = listOf(
        interest(uuidCoffee, "coffee", "Coffee"),
        interest(uuidTea, "tea", "Tea"),
        interest(uuidBeer, "beer", "Beer"),
    )

    private fun offlineCatalog() = listOf(
        interest("coffee", "coffee", "Coffee"),
        interest("tea", "tea", "Tea"),
        interest("beer", "beer", "Beer"),
    )

    private fun interest(id: String, slug: String, name: String) = Interest(
        id = id,
        slug = slug,
        name = name,
        emoji = "•",
        categorySlug = "food-drinks",
        categoryName = "Food & Drinks",
    )

    @Test
    fun `uuid keys pass through unchanged`() {
        val resolution = InterestIds.canonicalForServer(setOf(uuidCoffee, uuidTea), liveCatalog())

        assertEquals(setOf(uuidCoffee, uuidTea), resolution.ids)
        assertTrue(resolution.unresolved.isEmpty())
    }

    @Test
    fun `offline slugs map to live uuids`() {
        val resolution = InterestIds.canonicalForServer(setOf("coffee", "tea"), liveCatalog())

        assertEquals(setOf(uuidCoffee, uuidTea), resolution.ids)
        assertTrue(resolution.unresolved.isEmpty())
    }

    @Test
    fun `mixed selection is de-duplicated to one id per interest`() {
        // Same interest selected once via its offline slug and once via its
        // live UUID must not produce two join rows.
        val resolution = InterestIds.canonicalForServer(setOf("coffee", uuidCoffee), liveCatalog())

        assertEquals(setOf(uuidCoffee), resolution.ids)
    }

    @Test
    fun `offline catalogue cannot resolve because its ids are slugs`() {
        val resolution = InterestIds.canonicalForServer(setOf("coffee", "tea"), offlineCatalog())

        assertTrue(resolution.ids.isEmpty())
        assertEquals(setOf("coffee", "tea"), resolution.unresolved)
    }

    @Test
    fun `unknown non-uuid key is reported instead of dropped silently`() {
        val resolution = InterestIds.canonicalForServer(setOf(uuidCoffee, "teleporting"), liveCatalog())

        assertEquals(setOf(uuidCoffee), resolution.ids)
        assertEquals(setOf("teleporting"), resolution.unresolved)
    }

    @Test
    fun `empty selection resolves to nothing`() {
        val resolution = InterestIds.canonicalForServer(emptySet(), liveCatalog())

        assertTrue(resolution.ids.isEmpty())
        assertTrue(resolution.unresolved.isEmpty())
    }

    @Test
    fun `remap rewrites slugs onto live ids when the catalogue arrives`() {
        val remapped = InterestIds.remap(setOf("coffee", "tea"), liveCatalog())

        assertEquals(setOf(uuidCoffee, uuidTea), remapped)
    }

    @Test
    fun `remap keeps already canonical ids`() {
        val remapped = InterestIds.remap(setOf(uuidCoffee), liveCatalog())

        assertEquals(setOf(uuidCoffee), remapped)
    }

    @Test
    fun `remap preserves keys the catalogue does not know`() {
        val remapped = InterestIds.remap(setOf("coffee", "retired-interest"), liveCatalog())

        assertEquals(setOf(uuidCoffee, "retired-interest"), remapped)
    }

    @Test
    fun `remap of an empty selection stays empty`() {
        assertTrue(InterestIds.remap(emptySet(), liveCatalog()).isEmpty())
    }

    @Test
    fun `uuid detection`() {
        assertTrue(InterestIds.isUuid(uuidCoffee))
        assertTrue(InterestIds.isUuid(uuidCoffee.uppercase()))
        assertFalse(InterestIds.isUuid("coffee"))
        assertFalse(InterestIds.isUuid(""))
        assertFalse(InterestIds.isUuid("11111111-1111-4111-8111"))
    }

    @Test
    fun `canonicalOrNull normalises uuids and rejects slugs`() {
        assertEquals(uuidCoffee.lowercase(), InterestIds.canonicalOrNull(uuidCoffee.uppercase()))
        assertNull(InterestIds.canonicalOrNull("coffee"))
    }
}
