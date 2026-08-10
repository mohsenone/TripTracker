package com.peaks.tracker.data.map

import org.osmdroid.util.BoundingBox

/**
 * Downloadable region preset for style-based tile downloads (planet raster styles
 * like topo / satellite / streets), separate from the vector country packs.
 *
 * Bounds are **approximate rectangles** around each region (province shapes are
 * jagged; a rectangle covers most of the province plus a little of its neighbors).
 */
data class RegionPreset(
    val id: String,
    val nameFa: String,
    val north: Double,
    val south: Double,
    val east: Double,
    val west: Double,
    /** Default zoom range used for the tile crawl. */
    val zMin: Int,
    val zMax: Int,
    val isCountry: Boolean = false
) {
    /** osmdroid BoundingBox(north, east, south, west) — constructor order matters! */
    val box: BoundingBox
        get() = BoundingBox(north, east, south, west)
}

object RegionPresets {

    /** Whole Iran — same extents as the OpenAndroMaps Iran pack. */
    val IRAN = RegionPreset(
        id = "iran",
        nameFa = "ایران (کل)",
        north = 40.0, south = 25.0, east = 63.5, west = 44.0,
        zMin = 4, zMax = 11,
        isCountry = true
    )

    /** 31 Iranian provinces. z6–13 keeps each file in the 50 MB–1.5 GB range. */
    val PROVINCES = listOf(
        RegionPreset("east-azarbaijan", "آذربایجان شرقی", 39.6, 36.4, 48.3, 45.0, 6, 13),
        RegionPreset("west-azarbaijan", "آذربایجان غربی", 39.8, 35.9, 47.4, 44.2, 6, 13),
        RegionPreset("ardabil", "اردبیل", 39.7, 37.0, 48.9, 47.2, 6, 13),
        RegionPreset("isfahan", "اصفهان", 34.6, 30.4, 55.6, 49.4, 6, 13),
        RegionPreset("alborz", "البرز", 36.5, 35.5, 51.4, 50.3, 6, 13),
        RegionPreset("ilam", "ایلام", 34.0, 32.4, 48.0, 45.7, 6, 13),
        RegionPreset("bushehr", "بوشهر", 30.1, 27.3, 52.3, 50.4, 6, 13),
        RegionPreset("tehran", "تهران", 36.3, 35.1, 52.0, 50.3, 6, 13),
        RegionPreset("chaharmahal", "چهارمحال و بختیاری", 32.8, 31.0, 51.5, 49.7, 6, 13),
        RegionPreset("south-khorasan", "خراسان جنوبی", 34.9, 30.5, 60.8, 56.0, 6, 13),
        RegionPreset("razavi-khorasan", "خراسان رضوی", 37.6, 33.4, 61.4, 55.9, 6, 13),
        RegionPreset("north-khorasan", "خراسان شمالی", 38.5, 36.5, 58.5, 55.5, 6, 13),
        RegionPreset("khuzestan", "خوزستان", 33.0, 29.5, 50.6, 47.4, 6, 13),
        RegionPreset("zanjan", "زنجان", 37.7, 35.7, 49.6, 47.4, 6, 13),
        RegionPreset("semnan", "سمنان", 37.1, 34.3, 57.3, 51.9, 6, 13),
        RegionPreset("sistan", "سیستان و بلوچستان", 31.5, 25.0, 63.5, 58.7, 6, 13),
        RegionPreset("fars", "فارس", 31.6, 27.0, 55.6, 50.4, 6, 13),
        RegionPreset("qazvin", "قزوین", 36.8, 35.4, 50.6, 48.7, 6, 13),
        RegionPreset("qom", "قم", 35.4, 34.2, 51.6, 50.2, 6, 13),
        RegionPreset("kurdistan", "کردستان", 36.6, 34.7, 48.4, 45.5, 6, 13),
        RegionPreset("kerman", "کرمان", 31.9, 26.4, 59.7, 54.2, 6, 13),
        RegionPreset("kermanshah", "کرمانشاه", 35.4, 33.6, 48.0, 45.4, 6, 13),
        RegionPreset("kohgiluyeh", "کهگیلویه و بویراحمد", 31.5, 29.9, 51.9, 49.9, 6, 13),
        RegionPreset("golestan", "گلستان", 38.2, 36.5, 56.3, 53.7, 6, 13),
        RegionPreset("gilan", "گیلان", 38.6, 36.5, 50.6, 48.4, 6, 13),
        RegionPreset("lorestan", "لرستان", 34.6, 32.4, 50.1, 46.9, 6, 13),
        RegionPreset("mazandaran", "مازندران", 36.9, 35.7, 54.4, 50.5, 6, 13),
        RegionPreset("markazi", "مرکزی", 35.7, 33.4, 51.0, 48.9, 6, 13),
        RegionPreset("hormozgan", "هرمزگان", 29.0, 25.5, 59.6, 53.4, 6, 13),
        RegionPreset("hamedan", "همدان", 35.7, 33.9, 49.6, 47.7, 6, 13),
        RegionPreset("yazd", "یزد", 33.6, 29.4, 57.7, 53.4, 6, 13)
    )

    val ALL: List<RegionPreset> = listOf(IRAN) + PROVINCES

    fun byId(id: String): RegionPreset? = ALL.firstOrNull { it.id == id }
}