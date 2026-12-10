package com.makeout.app.core.chat

import ai.nexconn.chat.params.AreaCode
import org.junit.Assert.assertEquals
import org.junit.Test

class NexconnRegionTest {

    @Test
    fun `missing configuration resolves to the Saudi centre MakeOut uses`() {
        assertEquals(AreaCode.SA, nexconnAreaCodeFor(null))
        assertEquals(AreaCode.SA, nexconnAreaCodeFor(""))
        assertEquals(AreaCode.SA, nexconnAreaCodeFor("   "))
    }

    @Test
    fun `every supported centre maps case and space insensitively`() {
        assertEquals(AreaCode.BJ, nexconnAreaCodeFor("bj"))
        assertEquals(AreaCode.SG, nexconnAreaCodeFor(" SG "))
        assertEquals(AreaCode.NA, nexconnAreaCodeFor("na"))
        assertEquals(AreaCode.SA, nexconnAreaCodeFor("sa"))
        assertEquals(AreaCode.OM, nexconnAreaCodeFor("Om"))
    }

    @Test
    fun `the SDK default is never used by accident`() {
        // AreaCode defaults to SG inside InitParams. MakeOut must not inherit it:
        // an unset or unrecognised value falls back to the configured centre.
        assertEquals(AreaCode.SA, nexconnAreaCodeFor("singapore"))
        assertEquals(AreaCode.SA, nexconnAreaCodeFor("XX"))
    }
}
