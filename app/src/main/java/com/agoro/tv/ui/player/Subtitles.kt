package com.agoro.tv.ui.player

import com.agoro.tv.player.Track
import java.util.Locale

/**
 * The subtitle tracks in the order a viewer would want them offered: the ones
 * this box can draw, in a language they read, best first.
 *
 * A web release carries thirty languages in whatever order the muxer wrote
 * them, so "the first track" is Arabic or Bulgarian as often as not. That was
 * both what one press of Subtitles turned on and what the list opened at.
 *
 * Full tracks beat forced ones, which caption a few foreign lines and sit
 * blank for the rest of the film: on, and indistinguishable from broken.
 * Broadcast captions come after authored subtitles in the same language.
 * The sort is stable, so ties keep the stream's own order.
 */
internal fun rankSubtitles(
    tracks: List<Track>,
    preferred: String?,
    deviceLanguage: String? = Locale.getDefault().language,
): List<Track> = tracks.sortedWith(
    compareBy(
        { !it.supported },
        { languageRank(it, preferred, deviceLanguage) },
        { it.forced },
        { it.captions },
    )
)

/** 0 the viewer's own choice, 1 the TV's language, 2 English, 3 unlabelled, 4 any other. */
private fun languageRank(track: Track, preferred: String?, deviceLanguage: String?): Int = when {
    languageMatches(track.language, preferred) -> 0
    languageMatches(track.language, deviceLanguage) -> 1
    languageMatches(track.language, "en") -> 2
    track.language == null || track.language.equals("und", ignoreCase = true) -> 3
    else -> 4
}

/**
 * The subtitles a viewer would say are on.
 *
 * Not a forced track: the player selects those by itself, so the button read
 * "on" over a film showing nothing, and the first press of it turned off
 * something nobody could see.
 */
internal fun shownSubtitle(tracks: List<Track>): Track? =
    tracks.firstOrNull { it.selected && !it.forced }

/** What a title that has just opened should do about subtitles. */
internal sealed interface CarriedSubtitles {
    data object Leave : CarriedSubtitles
    data object TurnOff : CarriedSubtitles
    data class Show(val track: Track) : CarriedSubtitles
}

/**
 * Subtitles as the viewer left them, on a title they have not touched yet.
 *
 * A file can flag a track "default" and the player switches it on by itself,
 * whatever its language. That must not stand in for the viewer's choice: one
 * who reads English got Arabic because the file said so, and one who never
 * asked for subtitles got them in a language they may not read.
 *
 * [on] is null for a viewer who has never said. [chosen] is true once they
 * have picked something on this title, after which nothing here overrules it.
 */
internal fun carriedSubtitles(
    tracks: List<Track>,
    on: Boolean?,
    systemCaptions: Boolean,
    preferred: String?,
    chosen: Boolean,
    deviceLanguage: String? = Locale.getDefault().language,
): CarriedSubtitles {
    if (chosen) return CarriedSubtitles.Leave
    val current = shownSubtitle(tracks)
    if (on ?: systemCaptions) {
        val best = pickSubtitle(tracks, preferred, asked = false, deviceLanguage = deviceLanguage)
        return when {
            best != null && best.id != current?.id -> CarriedSubtitles.Show(best)
            best == null && current != null -> CarriedSubtitles.TurnOff
            else -> CarriedSubtitles.Leave
        }
    }
    val unwanted = current != null &&
        (on == false || languageRank(current, preferred, deviceLanguage) == 4)
    return if (unwanted) CarriedSubtitles.TurnOff else CarriedSubtitles.Leave
}

/**
 * The track "subtitles on" means, or null when nothing here will do.
 *
 * [asked] is whether the viewer pressed for it just now. A press gets the best
 * there is, whatever the language, because nothing at all reads as a broken
 * button. Carried over to the next title the bar is higher: an English reader
 * must not have Turkish put over their film because it was all it had.
 */
internal fun pickSubtitle(
    tracks: List<Track>,
    preferred: String?,
    asked: Boolean,
    deviceLanguage: String? = Locale.getDefault().language,
): Track? = rankSubtitles(tracks, preferred, deviceLanguage)
    .firstOrNull { it.supported }
    ?.takeIf { asked || (!it.forced && languageRank(it, preferred, deviceLanguage) < 4) }
