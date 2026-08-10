package com.peaks.tracker.data.map

import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourcePolicy
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.MapTileIndex

/**
 * Basemap tile sources for PeaksTracker.
 *
 * User can pick a style in-app (topo, street, satellite, dark, …).
 * Offline country packs still cache under [DEFAULT] (OSM France) for Iran reachability.
 *
 * Cache key = [OnlineTileSourceBase.name] — display and download MUST share the same primary name
 * when offline packs are involved.
 */
object MapTileSources {

    /** Flags: allow bulk offline packs + require meaningful user-agent. */
    private const val BULK_OK = 0
    private const val FLAG_UA = TileSourcePolicy.FLAG_USER_AGENT_MEANINGFUL

    /**
     * Esri World Topographic — fast CloudFront CDN when reachable.
     * URL scheme is z/y/x (not OSM z/x/y).
     */
    val ESRI_WORLD_TOPO: OnlineTileSourceBase = object : OnlineTileSourceBase(
        "EsriWorldTopo",
        0,
        17,
        256,
        "",
        arrayOf(
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Topo_Map/MapServer/tile/"
        ),
        "Tiles © Esri — Esri, TomTom, Garmin, FAO, NOAA, USGS, © OpenStreetMap contributors",
        TileSourcePolicy(/* maxConcurrent */ 6, BULK_OK or FLAG_UA)
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val z = MapTileIndex.getZoom(pMapTileIndex)
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            return "${baseUrl}$z/$y/$x"
        }
    }

    /**
     * Esri World Imagery — satellite / aerial.
     * URL scheme is z/y/x.
     */
    val ESRI_SATELLITE: OnlineTileSourceBase = object : OnlineTileSourceBase(
        "EsriSatellite",
        0,
        19,
        256,
        "",
        arrayOf(
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/"
        ),
        "Tiles © Esri — Maxar, Earthstar Geographics, GIS User Community",
        TileSourcePolicy(/* maxConcurrent */ 6, BULK_OK or FLAG_UA)
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val z = MapTileIndex.getZoom(pMapTileIndex)
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            return "${baseUrl}$z/$y/$x"
        }
    }

    /** Classic OpenTopoMap — contour lines / mountain topo (restored v2.9.2). */
    val OPEN_TOPO_MAP: OnlineTileSourceBase = XYTileSource(
        "OpenTopoMap",
        0,
        17,
        256,
        ".png",
        arrayOf(
            "https://a.tile.opentopomap.org/",
            "https://b.tile.opentopomap.org/",
            "https://c.tile.opentopomap.org/"
        ),
        "© OpenStreetMap © OpenTopoMap (CC-BY-SA)",
        TileSourcePolicy(/* maxConcurrent */ 2, BULK_OK or FLAG_UA)
    )

    /** OSM France style — often reachable from Iran when Esri is blocked. */
    val OSM_FRANCE: OnlineTileSourceBase = XYTileSource(
        "OSMFrance",
        0,
        19,
        256,
        ".png",
        arrayOf(
            "https://a.tile.openstreetmap.fr/osmfr/",
            "https://b.tile.openstreetmap.fr/osmfr/",
            "https://c.tile.openstreetmap.fr/osmfr/"
        ),
        "© OpenStreetMap contributors, tiles © OpenStreetMap France",
        TileSourcePolicy(/* maxConcurrent */ 4, BULK_OK or FLAG_UA)
    )

    /**
     * Standard OSM tiles (multiple EU mirrors). Good Iran reachability + low concurrent load.
     */
    val OSM_STANDARD: OnlineTileSourceBase = XYTileSource(
        "OSMStandard",
        0,
        19,
        256,
        ".png",
        arrayOf(
            "https://tile.openstreetmap.org/",
            "https://a.tile.openstreetmap.org/",
            "https://b.tile.openstreetmap.org/",
            "https://c.tile.openstreetmap.org/"
        ),
        "© OpenStreetMap contributors",
        TileSourcePolicy(/* maxConcurrent */ 2, BULK_OK or FLAG_UA)
    )

    /** Wikimedia maps — alternate OSM-based CDN. */
    val WIKIMEDIA_MAPS: OnlineTileSourceBase = XYTileSource(
        "WikimediaMaps",
        0,
        19,
        256,
        ".png",
        arrayOf(
            "https://maps.wikimedia.org/osm-intl/"
        ),
        "© OpenStreetMap contributors, tiles © Wikimedia",
        TileSourcePolicy(/* maxConcurrent */ 3, BULK_OK or FLAG_UA)
    )

    /** Carto Voyager — clean street basemap. */
    val CARTO_VOYAGER: OnlineTileSourceBase = XYTileSource(
        "CartoVoyager",
        0,
        20,
        256,
        ".png",
        arrayOf(
            "https://a.basemaps.cartocdn.com/rastertiles/voyager/",
            "https://b.basemaps.cartocdn.com/rastertiles/voyager/",
            "https://c.basemaps.cartocdn.com/rastertiles/voyager/"
        ),
        "© OpenStreetMap © CARTO",
        TileSourcePolicy(/* maxConcurrent */ 4, BULK_OK or FLAG_UA)
    )

    /** Carto Dark Matter — night / low-light basemap. */
    val CARTO_DARK: OnlineTileSourceBase = XYTileSource(
        "CartoDark",
        0,
        20,
        256,
        ".png",
        arrayOf(
            "https://a.basemaps.cartocdn.com/dark_all/",
            "https://b.basemaps.cartocdn.com/dark_all/",
            "https://c.basemaps.cartocdn.com/dark_all/"
        ),
        "© OpenStreetMap © CARTO",
        TileSourcePolicy(/* maxConcurrent */ 4, BULK_OK or FLAG_UA)
    )

    /** Humanitarian OSM — clear labels, good for trails context. */
    val OSM_HOT: OnlineTileSourceBase = XYTileSource(
        "OsmHot",
        0,
        19,
        256,
        ".png",
        arrayOf(
            "https://a.tile.openstreetmap.fr/hot/",
            "https://b.tile.openstreetmap.fr/hot/",
            "https://c.tile.openstreetmap.fr/hot/"
        ),
        "© OpenStreetMap contributors, tiles © HOT",
        TileSourcePolicy(/* maxConcurrent */ 3, BULK_OK or FLAG_UA)
    )

    /** CyclOSM — cycling / trail-oriented basemap with path emphasis. */
    val CYCLOSM: OnlineTileSourceBase = XYTileSource(
        "CyclOSM",
        0,
        20,
        256,
        ".png",
        arrayOf(
            "https://a.tile-cyclosm.openstreetmap.fr/cyclosm/",
            "https://b.tile-cyclosm.openstreetmap.fr/cyclosm/",
            "https://c.tile-cyclosm.openstreetmap.fr/cyclosm/"
        ),
        "© OpenStreetMap contributors, style © CyclOSM",
        TileSourcePolicy(/* maxConcurrent */ 3, BULK_OK or FLAG_UA)
    )

    /** Esri World Street Map — clear navigation-style streets. */
    val ESRI_STREETS: OnlineTileSourceBase = object : OnlineTileSourceBase(
        "EsriStreets",
        0,
        19,
        256,
        "",
        arrayOf(
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/"
        ),
        "Tiles © Esri — Esri, TomTom, Garmin, FAO, NOAA, USGS, © OpenStreetMap contributors",
        TileSourcePolicy(/* maxConcurrent */ 6, BULK_OK or FLAG_UA)
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val z = MapTileIndex.getZoom(pMapTileIndex)
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            return "${baseUrl}$z/$y/$x"
        }
    }

    /**
     * Esri World Hillshade — shaded relief (pair with topo for 3D-like terrain feel).
     */
    val ESRI_HILLSHADE: OnlineTileSourceBase = object : OnlineTileSourceBase(
        "EsriHillshade",
        0,
        16,
        256,
        "",
        arrayOf(
            "https://server.arcgisonline.com/ArcGIS/rest/services/Elevation/World_Hillshade/MapServer/tile/"
        ),
        "Tiles © Esri — Source: Esri",
        TileSourcePolicy(/* maxConcurrent */ 4, BULK_OK or FLAG_UA)
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val z = MapTileIndex.getZoom(pMapTileIndex)
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            return "${baseUrl}$z/$y/$x"
        }
    }

    /**
     * Esri World Terrain Base — colorized hypsometric relief, the "3D look" map
     * (jpeg256 tiles: hi-res JPEG).
     */
    val ESRI_TERRAIN: OnlineTileSourceBase = object : OnlineTileSourceBase(
        "EsriTerrain",
        0,
        14,
        256,
        "",
        arrayOf(
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Terrain_Base/MapServer/tile/"
        ),
        "Tiles © Esri — Source: Esri",
        TileSourcePolicy(/* maxConcurrent */ 4, BULK_OK or FLAG_UA)
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val z = MapTileIndex.getZoom(pMapTileIndex)
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            return "${baseUrl}$z/$y/$x"
        }
    }

    /** OSM Germany style — often reachable alternate mirror. */
    val OSM_DE: OnlineTileSourceBase = XYTileSource(
        "OsmDe",
        0,
        19,
        256,
        ".png",
        arrayOf(
            "https://tile.openstreetmap.de/"
        ),
        "© OpenStreetMap contributors",
        TileSourcePolicy(/* maxConcurrent */ 2, BULK_OK or FLAG_UA)
    )

    /** ÖPNV / transport map — good city labels. */
    val OEPNV_KARTE: OnlineTileSourceBase = XYTileSource(
        "OepnvKarte",
        0,
        18,
        256,
        ".png",
        arrayOf(
            "https://tileserver.memomaps.de/tilegen/"
        ),
        "© OpenStreetMap contributors, tiles © MeMoMaps",
        TileSourcePolicy(/* maxConcurrent */ 2, BULK_OK or FLAG_UA)
    )

    /**
     * Default for offline pack cache key (must stay stable across versions).
     * OSM France chosen for Iran accessibility during bulk download.
     */
    val DEFAULT: OnlineTileSourceBase = OSM_FRANCE

    /**
     * Default online basemap for new installs — OpenTopoMap (works without a paid key).
     */
    val DEFAULT_DISPLAY: OnlineTileSourceBase
        get() = OPEN_TOPO_MAP

    /**
     * Styles shown in the map-style picker.
     */
    val SELECTABLE_STYLES: List<OnlineTileSourceBase>
        get() = buildList {
            add(OPEN_TOPO_MAP)
            add(ESRI_WORLD_TOPO)
            add(ESRI_HILLSHADE)
            add(ESRI_TERRAIN)
            add(CYCLOSM)
            add(ESRI_STREETS)
            add(OSM_FRANCE)
            add(OSM_STANDARD)
            add(OSM_DE)
            add(OSM_HOT)
            add(CARTO_VOYAGER)
            add(CARTO_DARK)
            add(ESRI_SATELLITE)
            add(WIKIMEDIA_MAPS)
            add(OEPNV_KARTE)
        }

    /**
     * Ordered failover for bulk download.
     * First entry = cache key (must match [DEFAULT]).
     */
    val DOWNLOAD_CANDIDATES: List<OnlineTileSourceBase> = listOf(
        OSM_FRANCE,      // primary cache key + good Iran reachability
        OSM_STANDARD,    // extra OSM mirrors
        OSM_DE,
        WIKIMEDIA_MAPS,  // alternate CDN
        OSM_HOT,
        CARTO_VOYAGER,
        CYCLOSM,
        ESRI_WORLD_TOPO, // fast when CloudFront is open
        ESRI_TERRAIN,    // relief "3D look"
        OPEN_TOPO_MAP    // contours last (rate-limited)
    )

    /** Legacy cache names that may still hold tiles from older app versions. */
    val LEGACY_CACHE_SOURCES: List<OnlineTileSourceBase> = listOf(
        ESRI_WORLD_TOPO,
        OPEN_TOPO_MAP,
        OSM_FRANCE
    )

    fun byName(name: String?): OnlineTileSourceBase {
        if (name.isNullOrBlank()) return DEFAULT_DISPLAY
        return SELECTABLE_STYLES.firstOrNull { it.name() == name }
            ?: DOWNLOAD_CANDIDATES.firstOrNull { it.name() == name }
            ?: DEFAULT_DISPLAY
    }

    /**
     * Rough average bytes per raster tile for a style — used for download size
     * estimates & progress totals. Satellite is heavier than labels-only maps.
     */
    fun avgTileBytes(source: OnlineTileSourceBase): Long = when (source.name()) {
        ESRI_SATELLITE.name() -> 220_000L
        ESRI_WORLD_TOPO.name(), OPEN_TOPO_MAP.name() -> 95_000L
        ESRI_TERRAIN.name() -> 60_000L
        else -> 120_000L
    }

    fun displayLabelFa(source: OnlineTileSourceBase): String = displayLabel(source)

    fun displayLabel(source: OnlineTileSourceBase): String = when (source.name()) {
        OPEN_TOPO_MAP.name() -> "Topography (contours)"
        ESRI_WORLD_TOPO.name() -> "Esri Topo"
        ESRI_HILLSHADE.name() -> "3D Hillshade"
        ESRI_TERRAIN.name() -> "Terrain (3D relief)"
        CYCLOSM.name() -> "CyclOSM (trails)"
        ESRI_STREETS.name() -> "Navigation Streets"
        OSM_FRANCE.name() -> "OSM France"
        OSM_STANDARD.name() -> "OpenStreetMap"
        OSM_DE.name() -> "OSM Germany"
        OSM_HOT.name() -> "Humanitarian (HOT)"
        CARTO_VOYAGER.name() -> "Carto Voyager"
        CARTO_DARK.name() -> "Night (Carto Dark)"
        ESRI_SATELLITE.name() -> "Satellite (Esri)"
        WIKIMEDIA_MAPS.name() -> "Wikimedia"
        OEPNV_KARTE.name() -> "Transport map"
        else -> source.name()
    }

    fun displaySubtitleFa(source: OnlineTileSourceBase): String = displaySubtitle(source)

    fun displaySubtitle(source: OnlineTileSourceBase): String = when (source.name()) {
        OPEN_TOPO_MAP.name() -> "Contour lines — good for hiking"
        ESRI_WORLD_TOPO.name() -> "Fast Esri topo when CDN is open"
        ESRI_HILLSHADE.name() -> "Shaded relief — 3D terrain look"
        ESRI_TERRAIN.name() -> "Color relief — hypsometric 3D look"
        CYCLOSM.name() -> "Paths & tracks emphasized"
        ESRI_STREETS.name() -> "Clear street navigation basemap"
        OSM_FRANCE.name() -> "Often reachable from Iran"
        OSM_STANDARD.name() -> "Standard OSM street map"
        OSM_DE.name() -> "Alternate OSM mirror"
        OSM_HOT.name() -> "Clear labels"
        CARTO_VOYAGER.name() -> "Clean city map"
        CARTO_DARK.name() -> "Low-light basemap"
        ESRI_SATELLITE.name() -> "Aerial / satellite imagery"
        WIKIMEDIA_MAPS.name() -> "Alternate OSM CDN"
        OEPNV_KARTE.name() -> "Transit-oriented labels"
        else -> ""
    }
}