package com.makeout.app.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Nexconn addressing is derived from the Supabase UUID, which is the only
 * identity the server and the client agree on. A conversation with no cached
 * peer must produce `null` so [MessagingRepositoryImpl] keeps using the
 * Supabase transport rather than opening a direct channel to a made-up id.
 */
class NexconnPeerIdTest {

    @Test
    fun `a supabase uuid maps to the dashless nexconn id`() {
        assertEquals(
            "74e63a4c775e465bb119c816be505e57",
            nexconnPeerId("74e63a4c-775e-465b-b119-c816be505e57"),
        )
    }

    @Test
    fun `an id that is already dashless is unchanged`() {
        assertEquals(
            "74e63a4c775e465bb119c816be505e57",
            nexconnPeerId("74e63a4c775e465bb119c816be505e57"),
        )
    }

    @Test
    fun `a missing cached peer falls back to the supabase transport`() {
        assertNull(nexconnPeerId(null))
    }

    @Test
    fun `a blank cached peer never becomes a channel target`() {
        assertNull(nexconnPeerId(""))
        assertNull(nexconnPeerId("   "))
    }
}
