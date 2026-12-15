package com.agoro.tv

import com.agoro.tv.data.CatalogueManifest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The shipped manifest itself, checked against the invariants the build is
 * supposed to guarantee. These are the ones whose failure is invisible in the
 * pipeline and obvious on the shelf.
 */
class ManifestAssetTest {

    private val manifest: CatalogueManifest by lazy {
        val file = File("src/main/assets/catalogue-manifest.json")
        assertTrue("shipped manifest is missing at ${file.absolutePath}", file.exists())
        Json { ignoreUnknownKeys = true; isLenient = true }
            .decodeFromString(CatalogueManifest.serializer(), file.readText())
    }

    /**
     * NFL RedZone is a linear channel, not one of the per-game pipes the
     * provider renames every Sunday — and it files it beside them, under PPV,
     * which is hidden_by_default. So the panel's filing did not bury the
     * channel, it switched it off: asked for by name 2026-09-09 ("will we get
     * redzone"), it was in the catalogue the whole time and on no shelf the
     * app draws.
     *
     * The correction is a MANUAL_SECTION entry in build_manifest.py, which
     * writes name_section. Not SECTION_OVERRIDE, which is keyed by channel key
     * and only ever reaches a collapse tile: RedZone is a single source with
     * no tile of its own, so an entry there resolves to nothing the app reads.
     * This asserts the correction where the app actually consults it.
     */
    @Test
    fun `NFL RedZone is on a shelf the app draws`() {
        val redZone = 1031379
        assertFalse("RedZone was dropped", redZone in manifest.dropStreamIds.toSet())
        // Against a PPV category, which is what it is filed under: the point
        // of the override is that it beats the provider's own shelf.
        val ppv = manifest.categories.live.entries
            .first { it.value.section == "PPV" }.key
        assertEquals("SPORTS", manifest.sectionFor(redZone, ppv))
        assertFalse("Sports is hidden", "SPORTS" in manifest.hiddenSections)
    }

    /** Two folds over the same streams disagreeing about which one represents
     *  the channel is what put NBC 4 New York on the Locals shelf twice: the
     *  app treats every tile primary as a survivor, so a stream folded away by
     *  one fold came back as the other's primary. */
    @Test
    fun `no stream is the primary of two different tiles`() {
        val owners = HashMap<Int, MutableList<String>>()
        manifest.collapse.live.forEach { (key, tile) ->
            owners.getOrPut(tile.primary) { mutableListOf() } += "collapse:$key"
        }
        manifest.metroLocals.forEach { (key, tile) ->
            owners.getOrPut(tile.primary) { mutableListOf() } += "metro:$key"
        }
        val shared = owners.filterValues { it.size > 1 }
        assertTrue("streams claimed by more than one tile: $shared", shared.isEmpty())
    }

    /** A stream folded into a metro tile must not also be a collapse member:
     *  the metro fold owns anything with a market. */
    @Test
    fun `metro members do not also sit in quality tiles`() {
        val metro = manifest.metroLocals.values
            .flatMap { listOf(it.primary) + it.sources }.toSet()
        val overlap = manifest.collapse.live
            .filterValues { tile -> tile.sources.any { it in metro } }
        assertTrue("collapse tiles holding metro members: ${overlap.keys}", overlap.isEmpty())
    }

    /** The metro fold picks its primary on measured picture, which is
     *  routinely the copy with the least useful name — so every metro tile
     *  has to carry the label the pipeline composed for it. */
    @Test
    fun `every metro tile names its primary`() {
        val unnamed = manifest.metroLocals.values
            .map { it.primary }
            .filter { manifest.displayName[it.toString()].isNullOrBlank() }
        assertTrue("metro primaries with no display name: $unnamed", unnamed.isEmpty())
    }

    /** Canada left the catalogue on 2026-08-22 — see KEEP_REGIONS in
     *  tools/manifest/build_manifest.py. A territory that comes back has to
     *  come back deliberately, in the build, not by a stale asset. */
    /**
     * A broadcaster feed is a literal url the player opens as-is. The build
     * checks each one the day it is added; this checks none ships malformed,
     * and that the two news tiles the feeds exist for still carry them.
     */
    @Test
    fun `broadcaster feeds are https playlists on the news tiles`() {
        manifest.collapse.live.forEach { (key, tile) ->
            tile.direct.forEach { url ->
                val path = url.substringBefore('?')
                assertTrue("$key: $url", url.startsWith("https://") && path.endsWith(".m3u8"))
            }
        }
        for (key in listOf("abcnews|US", "nbcnewsnow|US")) {
            assertTrue("$key carries its broadcaster feed",
                manifest.collapse.live[key]?.direct.orEmpty().isNotEmpty())
        }
    }

    @Test
    fun `canada is not a kept territory`() {
        assertFalse("CA is back in kept_regions", "CA" in manifest.keptRegions)
        assertFalse("CA is back in region_labels", "CA" in manifest.regionLabels.keys)
        val tiles = manifest.collapse.live.values.count { it.region == "CA" }
        assertEquals("collapse tiles still filed under CA", 0, tiles)
    }

    /** Every territory that opens a shelf needs a label, or the strip shows a
     *  bare region code. */
    @Test
    fun `every kept territory has a label`() {
        val missing = manifest.keptRegions.filterNot { manifest.regionLabels.containsKey(it) }
        assertTrue("territories with no label: $missing", missing.isEmpty())
    }

    /**
     * No movie shelf claims a rating the panel cannot back.
     *
     * TOP_RATED held four provider categories and three of them are ENCODES,
     * not charts: "TOP MOVIES 4K DOLBY AUDIO", "TOP MOVIES BLURAY" and "TOP
     * KIDS BLURAY", against one real chart in "EN - IMDB TOP 250". The
     * membership rule is a name match (build_manifest.py: 'IMDB TOP' in u or
     * u.startswith('TOP MOVIES') or 'TOP KIDS' in u) and it sorts by nothing,
     * so the shelf was labelled for a measurement it never made.
     *
     * Home makes the opposite call about the same films and writes its reason
     * down — "Highly rated films", a 7.4-8.7 band, NOT "Top films", because
     * the panel ships a rating with no vote count beside it. The two shelves
     * are different rules, so they must not wear one claim; this keeps the
     * unmeasured one from taking the measured one's words back.
     */
    @Test
    fun `no shelf claims a rating the panel cannot back`() {
        // Both axes, not just movies. The first version of this filtered
        // sections.movies alone, which would have let the same unbacked claim
        // reappear on a live shelf and said nothing.
        val claim = Regex("(?i)\\btop[ _-]?rated\\b")
        val offenders = (manifest.sections.movies + manifest.sections.live)
            .map { it.label }
            .filter { claim.containsMatchIn(it) }
        assertTrue(
            "shelves claiming a rating the membership rule never applies: $offenders. " +
                "Series keeps 'Top rated' because it is a measured cut " +
                "(rating_5based >= 4.5, in build_manifest.py) and is labelled in " +
                "Kotlin, not here; a manifest section is not.",
            offenders.isEmpty(),
        )
    }

    /**
     * The panel's German, Spanish, Italian and French libraries were half the
     * films on screen (2026-12-15). They leave by a hidden section and by a
     * series category list, and a rebuild that loses either brings back
     * thousands of dubs under English-looking titles.
     */
    @Test
    fun `the dubbed libraries are not carried`() {
        assertTrue("FOREIGN" in manifest.hiddenMovieSections)
        // DE - FILME 1940/2024 and ES - PELICULAS; then EN - DRAMA, which stays.
        for (id in listOf("117", "128")) {
            assertEquals("FOREIGN", manifest.categories.movies[id]?.section)
        }
        assertEquals("ALL_MOVIES", manifest.categories.movies["287"]?.section)
        // GERMANY SERIE and ESPANA NETFLIX; then ENGLISH SERIES, which stays.
        assertTrue(manifest.seriesCategoriesDropped.containsAll(listOf("209", "893")))
        assertTrue("156" !in manifest.seriesCategoriesDropped)
    }
}
