@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.agoro.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.agoro.tv.data.SportsEvent
import com.agoro.tv.ui.theme.NuxColors
import com.agoro.tv.ui.theme.NuxFocus
import com.agoro.tv.ui.theme.NuxShape

/**
 * The badges. As big as the card can carry, because they ARE the card.
 *
 * Sized up from 58dp: a crest PNG carries its own transparent margin, so the
 * mark a viewer actually sees is smaller than the box it is given, and at 58
 * it read as a token in a mostly empty frame rather than as the two clubs
 * playing. A broadcaster's own fixture card gives the badges the picture.
 *
 * The ceiling is VERTICAL and it is now the card edge itself: the card is
 * 240x135dp, so a 72dp badge keeps 31dp of air above and below it. 72 was
 * picked against a tighter ceiling — a quality chip used to sit in the top
 * corner and take the first 28dp of that clearance — and it stays because it
 * is the size that was looked at and judged right, not because it is forced.
 */
private val CREST_SIZE = 72.dp

/**
 * A live fixture as a 16:9 shelf card: the two club badges, the clubs, the
 * competition, and how far into the match you would be joining.
 *
 * It replaced [ChannelShelfCard] on the Home sport shelf, and the reason is
 * what that card was actually drawing. A PPV slot is a pipe — the same stream
 * id carries a different match tomorrow — so its logo is the PACK's, not the
 * match's: a square "Stan Sport" mark letterboxed into a 16:9 frame with grey
 * either side, repeated identically on the next card because the next match
 * is on the same pack. Three cards, one picture, none of them saying who is
 * playing. The slot's NAME was no better as a title: "AU (STAN 09) | Club
 * Brugge v Aston Villa UEFA Champi…" is marketing text that truncates before
 * it reaches the fixture, which then had to be repeated underneath.
 *
 * The badges come off the schedule fixture, so they are the two clubs and
 * nothing else, and where the schedule could not place a slot the manifest's
 * name-keyed index answers instead — both resolved in
 * SportsParser.applySchedule, before either screen sees the row. This card
 * used to read only the schedule's badge while the Sport tab read both, so
 * the same unplaced fixture wore crests there and initials here.
 *
 * With neither, [Artwork] draws the club's initials, which is still the match
 * rather than the pack.
 *
 * It takes no quality. The slot's advertised tier used to ride in a chip at
 * the top corner, and on a sport slot it is the least trustworthy text the
 * panel sends: it is read out of the same marketing paragraph this card exists
 * to stop billing, and the repo has measured "8K EXCLUSIVE" at 1080p30. Stream
 * tiers live in the player's button row, where a viewer who wants to know can
 * ask for them.
 */
@Composable
fun SportShelfCard(
    event: SportsEvent,
    /** 0f..1f through the match, or null when no kick-off is trusted. */
    progress: Float?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onFocus: () -> Unit = {},
    /** Applied to the clickable surface — the node that takes focus. */
    modifier: Modifier = Modifier,
) {
    // Caption outside the clickable surface: inside it the focus glow pools
    // behind the text and reads as a stain instead of a halo. Same rule as
    // [ChannelShelfCard], and the two sit in one row on Home.
    val focused = remember { mutableStateOf(false) }
    Column(modifier = Modifier.width(240.dp)) {
        Surface(
            onClick = onClick,
            modifier = modifier
                .dpadLongPress(onLongClick)
                .focusHalo(NuxShape.Card, focused)
                .onFocusChanged {
                    focused.value = it.isFocused
                    if (it.isFocused) onFocus()
                },
            shape = ClickableSurfaceDefaults.shape(NuxShape.Card),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                focusedContainerColor = Color.Transparent,
                contentColor = NuxColors.OnSurface,
                focusedContentColor = NuxColors.OnSurface,
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = NuxFocus.CardScale),
            border = ClickableSurfaceDefaults.border(focusedBorder = NuxFocus.ring16),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(NuxShape.Card)
                    .background(NuxColors.SurfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    ClubCrest(event.homeCrest, event.home, CREST_SIZE, MaterialTheme.typography.titleLarge)
                    // The word between two 72dp badges. At the metadata floor
                    // it read as a smudge rather than as the thing that makes
                    // the two crests a fixture.
                    Text(
                        text = "v",
                        style = MaterialTheme.typography.labelLarge,
                        color = NuxColors.OnSurfaceDim,
                    )
                    ClubCrest(event.awayCrest, event.away, CREST_SIZE, MaterialTheme.typography.titleLarge)
                }
                if (progress != null && progress > 0f) {
                    ProgressTrack(progress, Modifier.align(Alignment.BottomStart))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        // The fixture leads, because the fixture is what the card is. The
        // slot's own name never appears: it is the pipe's label, and a viewer
        // choosing a match does not choose a pipe.
        Text(
            text = event.title,
            style = MaterialTheme.typography.titleSmall,
            // Explicit: outside the Surface, so it inherits no content colour
            // and tv-material3's default is black.
            color = NuxColors.OnSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        // The competition, which is half of how a viewer decides whether this
        // match is theirs. Body copy, not metadata — same rule as the
        // now-showing line on [ChannelShelfCard], and the two sit in one row.
        Text(
            text = event.league.ifBlank { "Live" },
            style = MaterialTheme.typography.bodyMedium,
            color = NuxColors.OnSurfaceDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}

/**
 * One club badge. Transparent behind it — the card already supplies the
 * container, and [Artwork]'s own slab would draw a second box inside the
 * first. Fit, not Crop: a crest cropped to a square is a crest with its
 * edges cut off.
 *
 * ESPN keeps a second drawing of most badges for dark backgrounds, and this
 * app is one: Juventus is a black J, and on a charcoal card it was a smudge.
 * The few clubs without one fall back to the ordinary badge.
 */
@Composable
internal fun ClubCrest(
    url: String?,
    club: String,
    size: androidx.compose.ui.unit.Dp,
    monogramStyle: androidx.compose.ui.text.TextStyle,
) {
    val dark = remember(url) { darkCrest(url) }
    var darkFailed by remember(url) { mutableStateOf(false) }
    val useDark = dark != null && !darkFailed
    Artwork(
        imageUrl = if (useDark) dark else url,
        title = club,
        contentScale = ContentScale.Fit,
        modifier = Modifier.size(size),
        // Scales with the box: a club with no crest falls back to its initials.
        monogramStyle = monogramStyle,
        background = Color.Transparent,
        onFailed = { if (useDark) darkFailed = true },
    )
}

private val ESPN_BADGE = Regex("(a\\.espncdn\\.com/i/teamlogos/(?:soccer|nfl|nba))/500/")

/** The dark-background drawing of an ESPN badge, or null for any other url. */
internal fun darkCrest(url: String?): String? =
    url?.takeIf { ESPN_BADGE.containsMatchIn(it) }?.replace(ESPN_BADGE, "\$1/500-dark/")
