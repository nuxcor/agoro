package com.agoro.tv

import com.agoro.tv.player.Track
import com.agoro.tv.player.subtitleLabel
import com.agoro.tv.ui.components.darkCrest
import com.agoro.tv.ui.player.CarriedSubtitles
import com.agoro.tv.ui.player.carriedSubtitles
import com.agoro.tv.ui.player.pickSubtitle
import com.agoro.tv.ui.player.rankSubtitles
import com.agoro.tv.ui.player.shownSubtitle
import com.agoro.tv.ui.screens.splitGenres
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitlesTest {

    private fun track(
        id: String,
        language: String?,
        forced: Boolean = false,
        captions: Boolean = false,
        supported: Boolean = true,
    ) = Track(id, id, selected = false, supported = supported, language = language, forced = forced, captions = captions)

    @Test
    fun `one press on a thirty-language film turns on English, not the first track`() {
        val tracks = listOf(track("ar", "ar"), track("bg", "bul"), track("en", "eng"))
        assertEquals("en", pickSubtitle(tracks, null, asked = true, deviceLanguage = "en")?.id)
    }

    @Test
    fun `the remembered language beats the TV's own`() {
        val tracks = listOf(track("en", "en"), track("fr", "fre"))
        assertEquals("fr", pickSubtitle(tracks, "fr", asked = true, deviceLanguage = "en")?.id)
    }

    @Test
    fun `the full track beats the forced one that sits in front of it`() {
        val tracks = listOf(track("forced", "en", forced = true), track("full", "en"))
        assertEquals("full", pickSubtitle(tracks, null, asked = true, deviceLanguage = "en")?.id)
    }

    @Test
    fun `a track this box cannot draw is never picked`() {
        val tracks = listOf(track("broken", "en", supported = false), track("cc", null, captions = true))
        assertEquals("cc", pickSubtitle(tracks, "en", asked = true, deviceLanguage = "en")?.id)
        assertNull(pickSubtitle(tracks.take(1), "en", asked = true, deviceLanguage = "en"))
    }

    @Test
    fun `a press takes any language, a carry-over does not`() {
        val turkish = listOf(track("tr", "tur"))
        assertEquals("tr", pickSubtitle(turkish, "en", asked = true, deviceLanguage = "en")?.id)
        assertNull(pickSubtitle(turkish, "en", asked = false, deviceLanguage = "en"))
    }

    @Test
    fun `captions with no language carry over to the next channel`() {
        val tracks = listOf(track("cc", null, captions = true))
        assertEquals("cc", pickSubtitle(tracks, null, asked = false, deviceLanguage = "en")?.id)
    }

    @Test
    fun `the list keeps the stream's order between equals`() {
        val tracks = listOf(track("tr", "tr"), track("en", "en"), track("ar", "ar"))
        assertEquals(listOf("en", "tr", "ar"), rankSubtitles(tracks, null, "en").map { it.id })
    }

    @Test
    fun `labels lead with the language`() {
        assertEquals("English", subtitleLabel("English", null, forced = false, captions = false))
        assertEquals("English", subtitleLabel("English", "english", forced = false, captions = false))
        assertEquals("English (SDH)", subtitleLabel("English", "SDH", forced = false, captions = false))
        assertEquals("English SDH", subtitleLabel("English", "English SDH", forced = false, captions = false))
        assertEquals("English (forced)", subtitleLabel("English", "Forced", forced = true, captions = false))
        assertEquals("Captions", subtitleLabel(null, null, forced = false, captions = true))
    }

    @Test
    fun `a forced track the player chose for itself does not count as on`() {
        val forced = track("forced", "en", forced = true).copy(selected = true)
        assertNull(shownSubtitle(listOf(forced, track("full", "en"))))
        assertEquals("full", shownSubtitle(listOf(track("full", "en").copy(selected = true)))?.id)
    }

    @Test
    fun `genres in five languages land on one chip`() {
        assertEquals(listOf("Comedy"), splitGenres("Comedia / Komödie / Commedia / Comedy"))
        assertEquals(listOf("Crime", "Mystery"), splitGenres("Crimen, Misterio, KRIMI"))
    }

    @Test
    fun `only ESPN badges have a dark drawing to ask for`() {
        assertEquals(
            "https://a.espncdn.com/i/teamlogos/soccer/500-dark/111.png",
            darkCrest("https://a.espncdn.com/i/teamlogos/soccer/500/111.png"),
        )
        assertNull(darkCrest("https://example.com/500/111.png"))
        assertNull(darkCrest(null))
    }

    @Test
    fun `the file's default track does not stand in for the viewer's language`() {
        val tracks = listOf(track("ar", "ar").copy(selected = true), track("en", "en"))
        fun carried(on: Boolean?, chosen: Boolean = false) = carriedSubtitles(
            tracks, on, systemCaptions = false, preferred = "en", chosen = chosen, deviceLanguage = "en",
        )
        assertEquals(CarriedSubtitles.Show(tracks[1]), carried(on = true))
        assertEquals(CarriedSubtitles.TurnOff, carried(on = false))
        assertEquals(CarriedSubtitles.TurnOff, carried(on = null))
        // Arabic picked by hand on this film stays.
        assertEquals(CarriedSubtitles.Leave, carried(on = true, chosen = true))
    }
}
