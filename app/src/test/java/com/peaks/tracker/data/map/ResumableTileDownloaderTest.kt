package com.peaks.tracker.data.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.MapTileIndex

/**
 * Pure-logic tests for the tile enumerator. The downloader is a coroutine/IO
 * component; here we only test the deterministic index math (Bug A memory is
 * structural; Bug B dateline wrap is asserted below).
 */
class ResumableTileDownloaderTest {

    private fun decode(box: BoundingBox, zoomMin: Int, zoomMax: Int): Set<Pair<Int, Int>> {
        val set = mutableSetOf<Pair<Int, Int>>()
        val map = ResumableTileDownloader.enumerateTiles(box, zoomMin, zoomMax)
        for ((z, indices) in map) {
            for (idx in indices) {
                assertEquals(z, MapTileIndex.getZoom(idx))
                set.add(MapTileIndex.getX(idx) to MapTileIndex.getY(idx))
            }
        }
        return set
    }

    @Test
    fun normalBoxEnumeratesExpectedTiles() {
        // lonWest=-10, lonEast=10, latNorth=10, latSouth=-10, z=2 → 2x2 = 4 tiles.
        val box = BoundingBox(10.0, 10.0, -10.0, -10.0)
        val tiles = decode(box, 2, 2)
        assertEquals(4, tiles.size)
        assertEquals(
            setOf(
                1 to 1, 1 to 2,
                2 to 1, 2 to 2
            ),
            tiles
        )
        assertEquals(4, ResumableTileDownloader.countTiles(box, 2, 2))
    }

    @Test
    fun datelineWrapBoxEnumeratesTwoSegments() {
        // Crosses the antimeridian: lonWest=170, lonEast=-170, z=2.
        // xWest≈3, xEast≈0 → segments [3..3] and [0..0]; y∈{1,2}.
        val box = BoundingBox(10.0, -170.0, -10.0, 170.0)
        assertTrue("box must represent a dateline wrap", box.lonWest > box.lonEast)
        val tiles = decode(box, 2, 2)
        assertEquals(4, tiles.size)
        assertEquals(
            setOf(
                0 to 1, 0 to 2,
                3 to 1, 3 to 2
            ),
            tiles
        )
        assertEquals(4, ResumableTileDownloader.countTiles(box, 2, 2))
    }

    @Test
    fun countTilesMatchesEnumerateAcrossZooms() {
        val box = BoundingBox(35.0, 54.0, 24.0, 44.0) // Iran-ish, no wrap
        for (z in 0..5) {
            val enumerated = ResumableTileDownloader.enumerateTiles(box, z, z)
            val expected = enumerated.values.sumOf { it.size }
            assertEquals(expected, ResumableTileDownloader.countTiles(box, z, z).toInt())
        }
    }
}
