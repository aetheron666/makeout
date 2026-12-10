package com.makeout.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LocationAudienceTest {

    @Test
    fun `default sharing state is private`() {
        val sharing = LocationSharing()
        assertFalse(sharing.enabled)
        assertEquals(LocationAudience.MATCHES, sharing.audience)
        assertEquals(emptySet<String>(), sharing.selectedUserIds)
    }

    @Test
    fun `the three audiences parse from the server`() {
        assertEquals(LocationAudience.EVERYONE, LocationAudience.fromApi("everyone"))
        assertEquals(LocationAudience.MATCHES, LocationAudience.fromApi("MATCHES"))
        assertEquals(LocationAudience.SELECTED, LocationAudience.fromApi("selected"))
    }

    @Test
    fun `an unknown audience falls back to the narrowest useful default`() {
        assertEquals(LocationAudience.MATCHES, LocationAudience.fromApi("public"))
        assertEquals(LocationAudience.MATCHES, LocationAudience.fromApi(null))
    }
}
