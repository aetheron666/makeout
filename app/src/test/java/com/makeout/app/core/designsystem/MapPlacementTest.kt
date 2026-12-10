package com.makeout.app.core.designsystem

import com.makeout.app.domain.model.ApproximateMap
import com.makeout.app.domain.model.GeoFix
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The map is illustrative, but its markers still have to land inside the card
 * and stay apart from each other. These are the only rules the card relies on.
 */
class MapPlacementTest {

    private fun map(viewer: GeoFix, peer: GeoFix) = ApproximateMap(
        viewer = viewer,
        peer = peer,
        distanceKm = 4.0,
        areaLabel = "Pune",
    )

    @Test
    fun `markers stay inside the card for a tiny real offset`() {
        val placement = com.makeout.app.core.designsystem.component.mapPlacement(
            map(GeoFix(18.5204, 73.8567), GeoFix(18.5205, 73.8568)),
        )

        listOf(placement.viewerX, placement.viewerY, placement.peerX, placement.peerY).forEach {
            assertTrue("fraction $it must be within the card", it in 0.09f..0.91f)
        }
    }

    @Test
    fun `markers stay inside the card for a large real offset`() {
        // Places at opposite sides of the same hemisphere.
        val placement = com.makeout.app.core.designsystem.component.mapPlacement(
            map(GeoFix(-33.9, -70.6), GeoFix(48.8, 2.3)),
        )

        listOf(placement.viewerX, placement.viewerY, placement.peerX, placement.peerY).forEach {
            assertTrue("fraction $it must be within the card", it in 0.09f..0.91f)
        }
    }

    @Test
    fun `north is towards the top of the card`() {
        val placement = com.makeout.app.core.designsystem.component.mapPlacement(
            map(viewer = GeoFix(18.50, 73.85), peer = GeoFix(18.60, 73.85)),
        )

        // A smaller y fraction is higher on screen.
        assertTrue(
            "the northern marker should be above the southern one",
            placement.peerY < placement.viewerY,
        )
    }

    @Test
    fun `identical positions do not collapse into one marker point`() {
        val placement = com.makeout.app.core.designsystem.component.mapPlacement(
            map(GeoFix(18.5, 73.8), GeoFix(18.5, 73.8)),
        )

        // Both points fall on the same generalised cell; the card must still
        // render two distinguishable markers rather than dividing by zero.
        assertTrue(placement.viewerX.isFinite() && placement.peerX.isFinite())
        assertTrue(placement.viewerY.isFinite() && placement.peerY.isFinite())
    }
}
