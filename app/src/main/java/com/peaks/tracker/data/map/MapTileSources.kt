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
     * Map.ir (نقشهٔ مپ) raster basemap — Persian labels, good Iran reachability.
     * Requires [MapIrConfig.API_KEY] via osmdroid additionalHttpRequestProperties.
     */
    val MAP_IR: OnlineTileSourceBase = XYTileSource(
        "MapIr",
        0,
        20,
        256,
        ".png",
        arrayOf(MapIrConfig.TILE_BASE),
        "",
        TileSourcePolicy(/* maxConcurrent */ 4, BULK_OK or FLAG_UA)
    )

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

    /**
     * Default for offline pack cache key (must stay stable across versions).
     * OSM France chosen for Iran accessibility during bulk download.
     */
    val DEFAULT: OnlineTileSourceBase = OSM_FRANCE

    /**
     * Default online basemap for new installs — Map.ir when API key is configured,
     * otherwise OpenTopoMap (works without a paid key).
     */
    val DEFAULT_DISPLAY: OnlineTileSourceBase
        get() = if (MapIrConfig.isConfigured) MAP_IR else OPEN_TOPO_MAP

    /**
     * Styles shown in the map-style picker.
     * Map.ir only listed when a build-time API key is present.
     */
    val SELECTABLE_STYLES: List<OnlineTileSourceBase>
        get() = buildList {
            if (MapIrConfig.isConfigured) add(MAP_IR)
            add(OPEN_TOPO_MAP)
            add(ESRI_WORLD_TOPO)
            add(OSM_FRANCE)
            add(OSM_STANDARD)
            add(OSM_HOT)
            add(CARTO_VOYAGER)
            add(CARTO_DARK)
            add(ESRI_SATELLITE)
            add(WIKIMEDIA_MAPS)
        }

    /**
     * Ordered failover for bulk download.
     * First entry = cache key (must match [DEFAULT]).
     */
    val DOWNLOAD_CANDIDATES: List<OnlineTileSourceBase> = listOf(
        OSM_FRANCE,      // primary cache key + good Iran reachability
        MAP_IR,          // Persian basemap when API key works
        OSM_STANDARD,    // extra OSM mirrors
        WIKIMEDIA_MAPS,  // alternate CDN
        OSM_HOT,
        CARTO_VOYAGER,
        ESRI_WORLD_TOPO, // fast when CloudFront is open
        OPEN_TOPO_MAP    // contours last (rate-limited)
    )

    /** Legacy cache names that may still hold tiles from older app versions. */
    val LEGACY_CACHE_SOURCES: List<OnlineTileSourceBase> = listOf(
        MAP_IR,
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

    fun displayLabelFa(source: OnlineTileSourceBase): String = displayLabel(source)

    fun displayLabel(source: OnlineTileSourceBase): String = when (source.name()) {
        MAP_IR.name() -> "Map.ir"
        OPEN_TOPO_MAP.name() -> "Topography (contours)"
        ESRI_WORLD_TOPO.name() -> "Esri Topo"
        OSM_FRANCE.name() -> "OSM France"
        OSM_STANDARD.name() -> "OpenStreetMap"
        OSM_HOT.name() -> "Humanitarian (HOT)"
        CARTO_VOYAGER.name() -> "Carto Voyager"
        CARTO_DARK.name() -> "Night (Carto Dark)"
        ESRI_SATELLITE.name() -> "Satellite (Esri)"
        WIKIMEDIA_MAPS.name() -> "Wikimedia"
        else -> source.name()
    }

    fun displaySubtitleFa(source: OnlineTileSourceBase): String = displaySubtitle(source)

    fun displaySubtitle(source: OnlineTileSourceBase): String = when (source.name()) {
        MAP_IR.name() -> "Persian basemap for Iran"
        OPEN_TOPO_MAP.name() -> "Contour lines — good for hiking"
        ESRI_WORLD_TOPO.name() -> "Fast Esri topo when CDN is open"
        OSM_FRANCE.name() -> "Often reachable from Iran"
        OSM_STANDARD.name() -> "Standard OSM street map"
        OSM_HOT.name() -> "Clear labels"
        CARTO_VOYAGER.name() -> "Clean city map"
        CARTO_DARK.name() -> "Low-light basemap"
        ESRI_SATELLITE.name() -> "Aerial / satellite imagery"
        WIKIMEDIA_MAPS.name() -> "Alternate OSM CDN"
        else -> ""
    }
}
