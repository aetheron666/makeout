package com.makeout.app.data.remote.dto

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.3 RPC contract test.
 *
 * PostgREST resolves `rpc/complete_onboarding` by argument *name*. The client
 * previously encoded `birthDate`, so the request never matched the deployed
 * function. This asserts the wire keys are exactly the canonical snake_case
 * contract, with value shapes matching the PostgreSQL types.
 */
class OnboardingPayloadDtoTest {

    private val payload = OnboardingPayloadDto(
        displayName = "Alex",
        birthDate = "1995-06-15",
        gender = "woman",
        intent = "dating",
        bio = "Hello",
        heightCm = 172,
        maritalStatus = "single",
        zodiac = "gemini",
        interestIds = listOf("11111111-1111-4111-8111-111111111111"),
        discoverGenders = listOf("man"),
        minAge = 21,
        maxAge = 40,
        maxDistanceKm = 30,
        discoverIntent = "dating",
    )

    @Test
    fun `payload keys match the deployed function arguments`() {
        val encoded = Json
            .parseToJsonElement(Json.encodeToString(OnboardingPayloadDto.serializer(), payload))
            .jsonObject

        assertEquals(
            setOf(
                "display_name",
                "birth_date",
                "discover_genders",
                "discover_intent",
                "gender",
                "height_cm",
                "intent",
                "interest_ids",
                "marital_status",
                "max_age",
                "max_distance_km",
                "min_age",
                "zodiac",
                "bio",
            ),
            encoded.keys,
        )
        assertTrue("birth_date must be snake_case", encoded.containsKey("birth_date"))
        assertFalse("camelCase key breaks PostgREST resolution", encoded.containsKey("birthDate"))
        assertEquals(JsonPrimitive("1995-06-15"), encoded["birth_date"])
    }

    @Test
    fun `interest ids encode as a json array of uuid strings`() {
        val encoded = Json
            .parseToJsonElement(Json.encodeToString(OnboardingPayloadDto.serializer(), payload))
            .jsonObject

        val interests = encoded["interest_ids"] as JsonArray
        assertEquals(1, interests.size)
        assertEquals(
            JsonPrimitive("11111111-1111-4111-8111-111111111111"),
            interests[0],
        )
        // `discover_genders` maps onto gender_identity[]; a JSON array of strings.
        assertEquals(JsonPrimitive("man"), (encoded["discover_genders"] as JsonArray)[0])
    }

    @Test
    fun `nullable social fields are sent as explicit nulls`() {
        val encoded = Json
            .parseToJsonElement(
                Json.encodeToString(
                    OnboardingPayloadDto.serializer(),
                    payload.copy(maritalStatus = null, zodiac = null),
                ),
            )
            .jsonObject

        assertEquals(JsonNull, encoded["marital_status"])
        assertEquals(JsonNull, encoded["zodiac"])
    }
}
