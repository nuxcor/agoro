@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.agoro.tv.ui.screens

import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.agoro.tv.MainViewModel
import com.agoro.tv.data.ContentBundle
import com.agoro.tv.data.EpgProgram
import com.agoro.tv.data.LiveChannel
import com.agoro.tv.data.Movie
import com.agoro.tv.data.Series
import com.agoro.tv.data.SportsParser
import com.agoro.tv.ui.components.ChannelShelfCard
import com.agoro.tv.ui.components.SportShelfCard
import com.agoro.tv.ui.components.ContextMenu
import com.agoro.tv.ui.components.MenuAction
import com.agoro.tv.ui.components.MetaChip
import com.agoro.tv.ui.components.PosterCard
import com.agoro.tv.ui.components.SectionTitle
import com.agoro.tv.ui.components.ShelfBleed
import com.agoro.tv.ui.components.shelfRingRoom
import com.agoro.tv.ui.components.StatusAction
import com.agoro.tv.ui.components.StatusPane
import com.agoro.tv.ui.components.itemEntrance
import com.agoro.tv.ui.components.LocalArrivalFocusAllowed
import com.agoro.tv.ui.components.requestFocusRetrying
import androidx.compose.runtime.saveable.rememberSaveable
import com.agoro.tv.ui.theme.NuxColors
import com.agoro.tv.ui.theme.NuxFocus
import com.agoro.tv.ui.theme.NuxMotion
import com.agoro.tv.ui.theme.NuxShape
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import com.agoro.tv.data.isFavorite

/**
 * The landing screen: what you were watching, what you starred, where you
 * just were — under a hero describing whichever card is focused, with Search
 * pinned to the top-right the way every TV launcher offers it. Pure assembly;
 * the joins live in [Catalog] (built off the main thread by
 * [MainViewModel.catalog]) and [channelsInCategory].
 */
/**
 * How many items a fallback catalogue row carries. Long enough to browse, short
 * enough that Home never becomes a second, worse Movies tab.
 */
internal const val STARTER_ROW_LENGTH = 20

/**
 * The pinned hero's height, and the one number that decides whether Home looks
 * like a home screen.
 *
 * The lane the shelves get is what is left of a 540dp panel after the header
 * band (78dp), the bottom gutter (32dp) and this. At 170dp that left 260dp,
 * and a poster row needs 44dp of heading plus a 225dp poster: the bottom edge
 * of every poster row was cut off, and a channel row filled the lane so
 * exactly that not one pixel of the next heading showed. Home looked like a
 * screen with one row on it, which is the opposite of what a shelf layout is
 * for — the next row peeking under the current one is the whole invitation to
 * scroll.
 *
 * 110dp buys that back: 320dp of lane against a poster row of 269dp (44 + 225,
 * the year line having come off the Home cards with it) and a channel row of
 * 235dp. After the 24dp gap between rows that leaves 27dp of the next heading
 * showing under a poster row and 61dp under a channel row — enough to read
 * what is coming, which is the whole invitation.
 *
 * What it costs is the hero's third and fourth lines, which is the right thing
 * to spend: a hero is a caption for the card you are on, not the detail page.
 * The budget inside it is title 36 + line 32 + chips 40 = 108dp; see
 * [HomeHeroSlot].
 */
private val HOME_HERO_HEIGHT = 110.dp

/**
 * What long-pressing a Home card opens. Only the cards with actions OK cannot
 * reach get a menu — a channel (favorite, hide) and a Continue watching card
 * (start over, forget). A catalogue poster's every action is one OK press away
 * on its detail screen, and a menu offering only what OK already does is a
 * second way to do nothing new.
 */
private sealed interface HomeMenu {
    data class Channel(
        val channel: LiveChannel,
        /**
         * The shelf the card sits on — the only thing the menu still needs it
         * for is telling whether un-starring empties this card's slot. The
         * card's index went with the "Play" action that used it.
         */
        val row: List<LiveChannel>,
    ) : HomeMenu

    data class ResumedMovie(val movie: Movie) : HomeMenu
    data class ResumedSeries(val series: Series) : HomeMenu

    /** A catalogue poster on Home — Movies, Shows, Recently added. */
    data class CatalogMovie(val movie: Movie) : HomeMenu
    data class CatalogSeries(val series: Series) : HomeMenu
}

/**
 * Home's shelves, in the order they appear.
 *
 * An enum rather than string keys so both `when`s over it are exhaustive: a
 * shelf added here without a branch is a compile error rather than a blank row
 * that still occupies a scroll position.
 *
 * The three Genre slots are POSITIONAL: which genre sits in slot A is a
 * property of the catalogue, not of this enum, and it can change between
 * sessions as the library grows. That is deliberate — the alternative is a row
 * identity invented at runtime, and every focus anchor on this screen is keyed
 * by the enum's own name. A slot only reaches [HomeShelves.rowKeys] when a
 * shelf exists behind it, so the null branch in its rendering is a belt to the
 * braces rather than a state the list can actually be in.
 */
private enum class HomeRow {
    LiveSport, Recents, Continue, Favorites, New, Acclaimed,
    GenreA, GenreB, GenreC, StarterMovies, StarterSeries
}

/**
 * The LazyColumn key for a shelf. See the call site: a genre row is identified
 * by its genre so its list state does not outlive the genre it belonged to.
 */
private fun shelfKey(row: HomeRow, genres: List<Pair<String, List<Series>>>): String {
    val slot = GENRE_SLOTS.indexOf(row)
    return if (slot < 0) row.name else "${row.name}:${genres.getOrNull(slot)?.first.orEmpty()}"
}

/** The genre slots, in the order they appear. */
private val GENRE_SLOTS = listOf(HomeRow.GenreA, HomeRow.GenreB, HomeRow.GenreC)

/**
 * Everything the hero can describe, in one holder so the hero effect reads
 * one state for the rows and re-derives when any of them change — the guide
 * filling in, a favorite starred — without a composition read in between.
 */
private class HomeShelves(
    val rowKeys: List<HomeRow>,
    val liveSport: List<LiveFixture>,
    val continueRow: List<ContinueCard>,
    val favoritesRow: List<LiveChannel>,
    val recentsRow: List<LiveChannel>,
    val recentlyAdded: List<CatalogCard>,
    val starterMovies: List<Movie>,
    val starterSeries: List<Series>,
    val acclaimed: List<Movie>,
    /** Heading -> shows, one per genre slot, in [GENRE_SLOTS] order. */
    val genreShelves: List<Pair<String, List<Series>>>,
    val nowNext: Map<String, MainViewModel.NowNext>,
) {
    /** The shelf behind a genre slot, or null when the catalogue has no such genre. */
    fun genreAt(row: HomeRow): Pair<String, List<Series>>? {
        val slot = GENRE_SLOTS.indexOf(row)
        return if (slot < 0) null else genreShelves.getOrNull(slot)
    }

    fun sizeOf(row: HomeRow): Int = when (row) {
        HomeRow.LiveSport -> liveSport.size
        HomeRow.Continue -> continueRow.size
        HomeRow.Favorites -> favoritesRow.size
        HomeRow.Recents -> recentsRow.size
        HomeRow.StarterMovies -> starterMovies.size
        HomeRow.StarterSeries -> starterSeries.size
        HomeRow.New -> recentlyAdded.size
        HomeRow.Acclaimed -> acclaimed.size
        HomeRow.GenreA, HomeRow.GenreB, HomeRow.GenreC -> genreAt(row)?.second?.size ?: 0
    }

    /** The hero for the card at [index] in row [rowIndex], clamped to what exists. */
    fun heroAt(rowIndex: Int, index: Int): HomeHero? {
        val row = rowKeys.getOrNull(rowIndex) ?: rowKeys.firstOrNull() ?: return null
        fun <T> List<T>.at(): T? = getOrNull(index) ?: firstOrNull()
        // A catalogue title has no second line: its hero is the title, its
        // chips and a line of synopsis. Only live television does, and there
        // the second line is the programme.
        return when (row) {
            HomeRow.Continue -> when (val card = continueRow.at()) {
                is ContinueCard.MovieCard -> HomeHero(card.movie.toHero())
                is ContinueCard.SeriesCard -> HomeHero(card.series.toHero())
                null -> null
            }
            HomeRow.New -> when (val card = recentlyAdded.at()) {
                is CatalogCard.MovieCard -> HomeHero(card.movie.toHero())
                is CatalogCard.SeriesCard -> HomeHero(card.series.toHero())
                null -> null
            }
            HomeRow.LiveSport -> liveSport.at()?.let { fixtureHero(it) }
            HomeRow.Favorites -> favoritesRow.at()?.let { channelHero(it, nowNext[it.id]) }
            HomeRow.Recents -> recentsRow.at()?.let { channelHero(it, nowNext[it.id]) }
            HomeRow.StarterMovies -> starterMovies.at()?.let { HomeHero(it.toHero()) }
            HomeRow.StarterSeries -> starterSeries.at()?.let { HomeHero(it.toHero()) }
            HomeRow.Acclaimed -> acclaimed.at()?.let { HomeHero(it.toHero()) }
            HomeRow.GenreA, HomeRow.GenreB, HomeRow.GenreC ->
                genreAt(row)?.second?.at()?.let { HomeHero(it.toHero()) }
        }
    }
}

// internal, because [HomeHero] is: the hero shape is Home's own business and
// the shell only ever passes it back. Nothing outside this module calls Home.
@Composable
internal fun HomeLoungeTab(
    vm: MainViewModel,
    bundle: ContentBundle,
    onOpenMovie: (Movie) -> Unit,
    onOpenSeries: (Series) -> Unit,
    onPlay: () -> Unit,
    /** The debounced hero, hoisted so the shell can draw its backdrop full-bleed. */
    onHeroChange: (HomeHero?) -> Unit,
    /** Tab switch for Search and the empty-state escape hatches. */
    onBrowse: (HomeTab) -> Unit,
) {
    val favorites by vm.favorites.collectAsState()
    val recents by vm.recentChannels.collectAsState()
    val displayChannels by vm.displayChannels.collectAsState()
    val nowNext by vm.nowNext.collectAsState()
    // The catalogue rows, joined once off the main thread — Continue
    // watching, Recently added, the day-one shelves — see [Catalog]. They
    // never draw straight from the bundle: the index filters the parental
    // lock first, and Home is the screen that greets whoever switches the TV
    // on, so it is the last place that may put a locked category's artwork
    // on screen. "Not interested" is applied there too, to Home's rows only —
    // the film is still in Movies, in Shows and in search, because "not on
    // my home screen" is not "delete this".
    val catalog by vm.catalog.collectAsState()

    // Sport that has kicked off, for the shelf at the top.
    //
    // The Sport tab's own rows, not the raw parse — see
    // [MainViewModel.sportRows]. Home narrows them to what is under way and
    // decides nothing else, so its shelf is a subset of that tab by
    // construction rather than by two pipelines happening to agree.
    //
    // A minute clock, not System.currentTimeMillis() read in composition: a
    // fixture becomes live by the passage of time and nothing else, so with a
    // static read the shelf only appeared when something ELSE recomposed Home.
    // A minute is the resolution the rows themselves are re-derived on;
    // kick-offs are not announced to the second.
    val fixtures by vm.sportRows.collectAsState()
    val sportMinute by androidx.compose.runtime.produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            kotlinx.coroutines.delay(60_000)
        }
    }
    // The index is keyed on the bundle; only the window is keyed on the
    // minute. Together they rebuilt a map over every event slot once a minute.
    val sportSlots = remember(bundle.events) { bundle.events.associateBy { it.xtreamId } }
    val liveSport = remember(fixtures, bundle.events, sportMinute, sportSlots) {
        liveSportShelf(fixtures, bundle.events, sportMinute, sportSlots)
    }

    val favoritesRow = remember(displayChannels, favorites) {
        channelsInCategory(CATEGORY_FAVORITES, displayChannels, favorites, recents)
    }
    val recentsRow = remember(displayChannels, recents) {
        channelsInCategory(CATEGORY_RECENT, displayChannels, favorites, recents)
    }

    // displayChannels folds off the main thread and lands a beat after the
    // bundle, and the catalogue index a beat after that. Nothing is drawn in
    // those beats: the welcome pane would tell a viewer with favorites that
    // they have none, and the catalogue shelves would take focus a frame
    // before the live shelf was prepended above them — so Home opened
    // anchored on Movies with its first row scrolled off the top, and focus
    // on a film instead of on television.
    // A skeleton, not a black rectangle. Both of these gates are ordinary —
    // the channel fold and the catalogue index each take a beat on a 29,000
    // title playlist — but what they drew was `Box(Modifier.fillMaxSize())`,
    // nothing at all, on the screen the app BOOTS INTO. Movies and Shows
    // fixed exactly this and named the fault: a tab that opens blank is the
    // shape of a crash. Nothing in a skeleton is focusable, so the arrival
    // focus that follows is unaffected.
    if (displayChannels.isEmpty() && bundle.channels.isNotEmpty()) {
        HomeSkeleton()
        return
    }
    val shelves = catalog?.takeIf { it.index.bundle === bundle }
    if (shelves == null && (bundle.movies.isNotEmpty() || bundle.series.isNotEmpty())) {
        HomeSkeleton()
        return
    }
    val continueRow = shelves?.continueWatching.orEmpty()
    // Not a day-one row: what a provider just added is the reason to open the
    // app on any day, so this one stays whatever else Home is showing.
    val recentlyAdded = shelves?.recentlyAdded.orEmpty()

    // Day one has no history, and a launcher that greets a 20,000-item
    // playlist with an empty screen is the app's worst first impression. When
    // nothing personal exists yet, Home opens on the catalogue instead — and
    // each starter row retires only when the viewer has history OF ITS OWN
    // KIND.
    //
    // One flag for all three was wrong in a way that hid the app's main
    // event: resuming a single film filled continueRow, which retired the
    // starter CHANNELS row as well, so a viewer with no channel history at
    // all lost Live TV from Home entirely and was left looking at Recently
    // added — mostly series. Live earned its place back by not being governed
    // by what someone watched on demand.
    //
    // The two catalogue starters are a last resort now rather than the day-one
    // greeting, and on this provider they never appear at all: the curated
    // shelves below cover day one properly, so these stand down for them
    // wherever they exist. [buildCatalog] holds the rule.
    val starterMovies = shelves?.starterMovies.orEmpty()
    val starterSeries = shelves?.starterSeries.orEmpty()
    // The catalogue shelves, which are NOT day-one rows: they are the reason
    // to scroll on any day. Before them, Home after your first film was
    // nothing but a record of what you had already watched.
    val acclaimed = shelves?.acclaimedMovies.orEmpty()
    val genreShelves = shelves?.genreShelves.orEmpty()
    // No "Live channels" row any more, and the argument is the one this file
    // already made about the films and shows beside it: it was
    // displayChannels.take(20) — the alphabetical head of eighteen thousand
    // channels, nothing chosen about it — sitting FIFTH on Home, above
    // "Recently added", "Highly rated films" and every genre shelf. It opened
    // on 5 USA, 90'S - DIRECT and ALIBI because those sort first, which is the
    // whole of what it ever meant.
    //
    // The starter MOVIES and SERIES rows were demoted to last-and-usually-
    // absent for exactly this reason; this one was left where it was, so two
    // of the three were fixed. Day one now opens on shelves that all have a
    // reason for their order — Sport on now, Recently added, Highly rated
    // films, the genre shelves — and one fewer row is the right price for
    // none of them being arbitrary.

    // Only rows with something in them compose — an empty shelf is a dead
    // D-pad press (same rule as the browse tabs' Continue watching shortcut).
    val rowKeys = remember(
        liveSport, continueRow, favoritesRow, recentsRow, recentlyAdded,
        starterMovies, starterSeries, acclaimed, genreShelves,
    ) {
        // Live first, then films, then shows.
        //
        // Continue watching leads, and Recent channels follows it.
        //
        // This has been argued both ways and has now been decided twice. It
        // read Continue-then-Recent, was swapped on the reasoning that this is
        // a live TV app before it is a library — the common arrival being
        // someone coming back to a channel rather than to a half-watched film
        // — and is swapped back here by the owner's call. The live argument is
        // real and is why Recent sits immediately beneath rather than further
        // down; what it does not settle is that an unfinished thing is a
        // stronger claim on the top row than a finished one. Continue watching
        // is also absent entirely for anyone who has not started something, so
        // on the installs where the live argument is strongest the row order
        // is unchanged anyway.
        //
        // Everything after them runs live -> movies -> shows, so the shelf
        // order matches the rail order and the thing this app is primarily for
        // is the thing on screen when Home opens.
        buildList {
            // ON NOW sport takes the very top, above everything else.
            // It is the only shelf on this screen with a clock running
            // against it: a film waits, a channel waits, a match does not.
            // It is also absent most of the time, so it costs the usual
            // arrival nothing.
            if (liveSport.isNotEmpty()) add(HomeRow.LiveSport)
            if (continueRow.isNotEmpty()) add(HomeRow.Continue)
            if (recentsRow.isNotEmpty()) add(HomeRow.Recents)
            if (favoritesRow.isNotEmpty()) add(HomeRow.Favorites)
            // Recently added is a mixed catalogue row, so it trails the
            // typed ones rather than splitting them.
            if (recentlyAdded.isNotEmpty()) add(HomeRow.New)
            // Then the catalogue proper. These come last on purpose: what the
            // viewer was doing, and what has just arrived, both answer a
            // question they already have — these are for when they do not.
            if (acclaimed.isNotEmpty()) add(HomeRow.Acclaimed)
            genreShelves.indices.forEach { i -> GENRE_SLOTS.getOrNull(i)?.let(::add) }
            // Last, and usually absent. These two were the SECOND and THIRD
            // rows on a day-one Home and they were the provider's insertion
            // order — an arbitrary slice of the catalogue sitting above the
            // shelves that were actually chosen. They only exist now for the
            // playlist the curated shelves come up empty on (see
            // [buildCatalog]), and where they do appear they belong under
            // everything that had a reason for its order.
            if (starterMovies.isNotEmpty()) add(HomeRow.StarterMovies)
            if (starterSeries.isNotEmpty()) add(HomeRow.StarterSeries)
        }
    }

    if (rowKeys.isEmpty()) {
        LaunchedEffect(Unit) { onHeroChange(null) }
        // StatusPane focuses its primary action on arrival, which is what the
        // shell's boot-focus retry lands on.
        //
        // Search is one of the two offers here because the pill that normally
        // carries it lives in the hero, and the hero is not composed on this
        // path — leaving the only way to search a playlist of thousands
        // unreachable exactly when the viewer has nothing else to go on.
        StatusPane(
            title = "Welcome to Agorɔ",
            message = "Things you watch and star will gather here.",
            icon = Icons.Default.Home,
            primaryAction = StatusAction("Browse TV") { onBrowse(HomeTab.Live) },
            secondaryAction = StatusAction("Search") { onBrowse(HomeTab.Search) },
        )
        return
    }

    // Saveable, all of them: Home leaves composition for every detail page
    // and every channel, and coming back is a return, not a launch. The row
    // and the card within it are what "where I was" means here; whether a
    // card has ever taken focus is saved too so the first-arrival
    // scroll-to-top below stays spent.
    //
    // NOTHING in this scope reads them. A D-pad press writes the three and
    // that is the whole of its cost in composition: the hero and the row
    // snap are driven off them by snapshotFlow in effects, the arrival
    // requester rides on a card chosen once, and each shelf carries a
    // requester of its own. The first cut derived the hero from them in this
    // body and compared them in every card's modifier, so every press
    // re-executed the tab — seven flow reads, a dozen remembers, a new
    // LazyColumn content lambda — and invalidated every composed card to
    // find out that one of them had gained a requester.
    // Where UP at the top of the shelves goes. Null when nothing is above.
    val toTopNav = com.agoro.tv.ui.components.LocalTopNavFocus.current
    var focusedRow by rememberSaveable { mutableStateOf(0) }
    var focusedIndex by rememberSaveable { mutableStateOf(0) }
    // The focused row by NAME as well as by index: a shelf appearing above
    // it (the first favorite starred, a first resume) shifts every index
    // below, and the viewer's row must follow itself rather than hand its
    // slot to the newcomer.
    // Seeded from the row list, NOT hardcoded. This said Continue, and said it
    // from before Continue was the top row — so once Recents took the top
    // (2026-08-26) a fresh launch still resolved the viewer's row to Continue
    // watching and arrival focus went there, past the row above it. The name
    // is resolved before the index in currentRow(), so a stale name does not
    // fall through to position 0; it wins.
    //
    // firstOrNull, because on the very first composition the catalogue may not
    // have landed and rowKeys is empty. currentRow()'s index fallback covers
    // that frame, and rememberSaveable keeps a returning viewer's own row.
    var focusedRowKey by rememberSaveable {
        mutableStateOf(rowKeys.firstOrNull()?.name ?: HomeRow.Recents.name)
    }
    var hasFocused by rememberSaveable { mutableStateOf(false) }
    val rowKeysState = rememberUpdatedState(rowKeys)
    /** The viewer's row, by name first, else by index — read in effects only. */
    fun currentRow(): HomeRow {
        val keys = rowKeysState.value
        return keys.firstOrNull { it.name == focusedRowKey }
            ?: keys.getOrNull(focusedRow)
            ?: keys.first()
    }
    // Set by the context menu, consumed by the effects below in the frame
    // the menu leaves composition. Plain holders: nothing in composition
    // reads them, and arming one must not invalidate anything.
    val returnFocusPending = remember { booleanArrayOf(false) }
    // The action taken removes the card the menu was opened on.
    val removalPending = remember { booleanArrayOf(false) }
    // ...and that card was the last in its row, so the row goes with it.
    val rowGonePending = remember { booleanArrayOf(false) }
    // One requester per shelf, attached unconditionally, so no shelf has to
    // watch which row is focused. Focus has to come back after the menu
    // closes: a destructive action — "Not interested", "Remove from Continue
    // watching" — deletes the very card that opened the menu, so the focused
    // node is gone by the time the menu dismisses and focus falls to
    // nothing: the d-pad goes dead until the viewer leaves the screen. The
    // menu hands focus back to the viewer's row, and focusRestorer picks the
    // card within.
    val rowRequesters = remember { HomeRow.entries.associateWith { FocusRequester() } }

    // The hero describes the focused card — the remembered one on a return,
    // the first one on a fresh visit — so the screen never opens on an empty
    // header. DERIVED from the focus position and the rows' current data,
    // never snapshotted by the focus callback: a snapshot taken before the
    // guide had loaded described the channel as "Live" with no programme and
    // stayed that way until focus moved, while the card under it had long
    // since filled in. The rows ride in one updated state so the flow
    // re-derives when they change, and the first value is read here exactly
    // once — without observation, or this scope would follow every press —
    // so a return opens on its hero rather than on a blank header.
    val shelvesState = rememberUpdatedState(
        // EVERY shelf the lambda reads is a key. Miss one and the hero holder
        // keeps a stale copy of it: dismissing a film from "Highly rated films"
        // rebuilds the catalogue, but if that film was in no other row all the
        // listed keys still compare equal, so heroAt goes on describing a card
        // that is gone and sizeOf reports the count from before it went — which
        // is the number the menu-return effect uses to decide whether focus has
        // to step off the doomed card.
        remember(
            rowKeys, liveSport, continueRow, favoritesRow, recentsRow, recentlyAdded,
            starterMovies, starterSeries, acclaimed, genreShelves,
            nowNext,
        ) {
            HomeShelves(
                rowKeys, liveSport, continueRow, favoritesRow, recentsRow, recentlyAdded,
                starterMovies, starterSeries, acclaimed, genreShelves,
                nowNext,
            )
        },
    )
    val shownHero = remember {
        mutableStateOf(Snapshot.withoutReadObservation { shelvesState.value.heroAt(focusedRow, focusedIndex) })
    }
    val heroSink = rememberUpdatedState(onHeroChange)
    LaunchedEffect(Unit) {
        snapshotFlow { shelvesState.value.heroAt(focusedRow, focusedIndex) }
            .distinctUntilChanged()
            .collectLatest { hero ->
                // Debounced so travelling a row doesn't hard-cut the hero
                // (and the shell's backdrop with it) 5x/second. The first
                // value is the one composed above, so it passes straight
                // through to the shell.
                if (hero != shownHero.value) {
                    kotlinx.coroutines.delay(NuxMotion.HeroDebounceMs.toLong())
                    shownHero.value = hero
                }
                heroSink.value(hero)
                // One hero is on screen at a time, so this is the one guide
                // synopsis worth reading — after the debounce, so travelling
                // a row of channels costs no queries at all.
                val key = hero?.info?.plotKey ?: return@collectLatest
                if (!hero.info.plot.isNullOrBlank()) return@collectLatest
                val plot = vm.descriptionFor(key)?.takeIf { it.isNotBlank() } ?: return@collectLatest
                val filled = hero.copy(info = hero.info.copy(plot = plot))
                shownHero.value = filled
                heroSink.value(filled)
            }
    }

    val columnState = rememberLazyListState()
    // Row snapping (the browse grid's rule): the focused row aligns to the
    // top of the scrolling lane so the rows above scroll fully away instead
    // of leaving clipped caption slivers. The hero is pinned above the lane,
    // so row 0 is simply the top.
    //
    // Keyed on the ROW. This used to re-run on every card focus as a
    // "counter-snap" against the LazyColumn's own bring-into-view, which
    // meant a LEFT or RIGHT started a vertical animation to the row the
    // viewer was already on, and the two fought for the scroll mutex on
    // every horizontal move. A row snapped to the top leaves bring-into-view
    // nothing to do — it checks visibility before it scrolls — and the one
    // case where it does interrupt, a sideways press mid-snap, is what
    // snapRetrying is for.
    LaunchedEffect(Unit) {
        snapshotFlow { focusedRow }
            .distinctUntilChanged()
            .collectLatest { row ->
                snapRetrying { columnState.animateScrollToItem(row.coerceAtLeast(0)) }
            }
    }
    // Shelves arrive in waves: the catalogue lands first and the rows that
    // depend on displayChannels fold a beat later, so one can be prepended
    // above the lane's current position. The lane keeps its offset when that
    // happens, so Home opened anchored on Movies with the new row hidden off
    // the top — while the hero, which reads rowKeys.first(), was already
    // describing something the viewer could not see.
    //
    // Only before the first focus. After that the position is the viewer's, and
    // a late-arriving shelf must not move it under them.
    LaunchedEffect(rowKeys) {
        if (!hasFocused) {
            columnState.scrollToItem(0)
            return@LaunchedEffect
        }
        val index = rowKeys.indexOfFirst { it.name == focusedRowKey }
        if (index >= 0 && index != focusedRow) {
            focusedRow = index
            columnState.scrollToItem(index)
        }
        // A menu action just removed the last card of the viewer's row, and
        // the row with it: focus fell to nothing when it went. Seat it on
        // whatever row now holds that slot — see the menu effect below.
        if (rowGonePending[0] && index < 0) {
            rowGonePending[0] = false
            rowRequesters.getValue(currentRow()).requestFocusRetrying()
        }
    }
    // Saveable, so a return from a channel or a film does not stagger every
    // card in again: Home leaves composition for both, and the stamp was
    // re-taken on each return. Only a fresh launch animates.
    val entrance = rememberSaveable { android.os.SystemClock.uptimeMillis() }

    // Where focus lands on arrival: the card the viewer left, or the first
    // card of the first shelf on a fresh visit. Left to the shell's geometric
    // parking, focus went to whichever node existed first — which is the hero
    // band, since it composes a frame before the lazy rows do — so the app
    // opened (and every return from a detail page landed) above the shelves
    // rather than on anything to watch. Rides on the card itself; the shelf's
    // restorer is the fallback when that card has scrolled out of composition.
    //
    // The target is read ONCE, at composition, and without observation: the
    // requester rides on exactly one card for the whole visit, and a read
    // the composition tracked would bring every press back into this scope.
    // By row NAME, so a shelf that arrives above it in the meantime cannot
    // move the requester onto the wrong row's card.
    val cardFocus = remember { FocusRequester() }
    val arrival = remember {
        Snapshot.withoutReadObservation {
            val row = rowKeys.firstOrNull { it.name == focusedRowKey }
                ?: rowKeys.getOrNull(focusedRow)
                ?: rowKeys.first()
            row to focusedIndex
        }
    }
    // Once per visit (the rememberInitialFocus rule): the allowed flag flips
    // on every drawer round trip, and firing on that edge would drag focus
    // off wherever the viewer had since moved to.
    val arrivalAllowed = LocalArrivalFocusAllowed.current
    val arrivalPending = remember { booleanArrayOf(true) }
    LaunchedEffect(arrivalAllowed) {
        if (!arrivalAllowed || !arrivalPending[0]) return@LaunchedEffect
        arrivalPending[0] = false
        // The rows compose a frame after the column does; give the card a
        // moment before settling for its shelf.
        if (!cardFocus.requestFocusRetrying(retries = 6, intervalMs = 50)) {
            rowRequesters.getValue(currentRow()).requestFocusRetrying()
        }
    }

    var menu by remember { mutableStateOf<HomeMenu?>(null) }
    val focusManager = LocalFocusManager.current
    // Focus comes back in the SAME FRAME the menu unmounts, not after a wall-
    // clock wait. This used to delay 120ms and then retry for up to 600ms
    // more, and in that window Compose had already reseated focus on the
    // nearest node — the Search pill, clear across the screen — so a quick
    // press after closing acted on it. The request cannot be made before the
    // menu is gone: the dialog scaffold cancels any focus exit while it
    // stands, so a request made inside onDismiss is refused. Keyed on the
    // menu state, this runs once the frame that removed it has applied,
    // before the next key event can arrive.
    LaunchedEffect(menu) {
        if (menu != null || !returnFocusPending[0]) return@LaunchedEffect
        returnFocusPending[0] = false
        val row = currentRow()
        val doomedIndex = focusedIndex
        val sizeBefore = shelvesState.value.sizeOf(row)
        // First attempt immediately; the rest are the bounded fallback for a
        // row still recomposing — requestFocus REFUSES by returning false
        // rather than throwing.
        val landed = rowRequesters.getValue(row).requestFocusRetrying(retries = 5, intervalMs = 60)
        if (!landed || !removalPending[0]) return@LaunchedEffect
        removalPending[0] = false
        // The destructive case lands late: the write reaches the prefs, the
        // catalogue re-joins off the main thread, and only then does the row
        // drop the card — and focus with it, to nothing. The restorer has
        // just put focus back on that very card, so step off it NOW, to the
        // neighbour that survives, rather than wait for the loss and guess
        // whether the viewer had meanwhile moved somewhere on purpose. Only
        // when the card is still there: if the removal beat this effect the
        // restorer fell to the first card, which is already the answer.
        val stillThere = focusedIndex == doomedIndex && shelvesState.value.sizeOf(row) == sizeBefore
        if (!stillThere) return@LaunchedEffect
        if (!focusManager.moveFocus(FocusDirection.Right) &&
            !focusManager.moveFocus(FocusDirection.Left)
        ) {
            // The only card in its row: the row disappears with it, and the
            // rowKeys effect seats focus on whatever takes its place.
            rowGonePending[0] = true
        }
    }

    /** The arrival requester rides on exactly one card: the remembered one. */
    fun cardFocusModifier(row: HomeRow, index: Int): Modifier =
        if (row == arrival.first && index == arrival.second) {
            Modifier.focusRequester(cardFocus)
        } else Modifier

    fun noteFocus(row: HomeRow, rowIndex: Int, index: Int) {
        focusedRow = rowIndex
        focusedIndex = index
        focusedRowKey = row.name
        hasFocused = true
    }

    @Composable
    fun ChannelTile(
        channels: List<LiveChannel>,
        row: HomeRow,
        rowIndex: Int,
        index: Int,
        channel: LiveChannel,
    ) {
        val nn = nowNext[channel.id]
        Box(modifier = Modifier.itemEntrance(index, entrance)) {
            ChannelShelfCard(
                channel = channel,
                now = nn?.now,
                modifier = cardFocusModifier(row, index),
                onClick = {
                    vm.playChannels(channels, index)
                    onPlay()
                },
                onLongClick = { menu = HomeMenu.Channel(channel, channels) },
                onFocus = { noteFocus(row, rowIndex, index) },
            )
        }
    }

    /**
     * A catalogue poster, with TMDB's art when the provider shipped none.
     *
     * No year on Home, and that is a layout decision rather than an editorial
     * one. [PosterCard] reserves a caption line for the year whether or not it
     * draws one, which takes a poster card to ~257dp — more than the shelf
     * lane can show under the hero, so every Home poster row lost its bottom
     * edge to the screen. The year is on the card in Movies and Shows, where
     * the grid has the height for it, and on the detail page under it; on a
     * home shelf it is the least of what the artwork already says.
     */
    @Composable
    fun MoviePoster(
        movie: Movie,
        row: HomeRow,
        rowIndex: Int,
        index: Int,
        progress: Float? = null,
        onLongClick: (() -> Unit)? = null,
    ) {
        Box(modifier = Modifier.itemEntrance(index, entrance)) {
            PosterCard(
                title = movie.name,
                imageUrl = borrowedArt(vm, movie.artRef(), movie.poster),
                progress = progress,
                modifier = cardFocusModifier(row, index),
                onClick = { onOpenMovie(movie) },
                onLongClick = onLongClick,
                onFocus = { noteFocus(row, rowIndex, index) },
            )
        }
    }

    @Composable
    fun SeriesPoster(
        series: Series,
        row: HomeRow,
        rowIndex: Int,
        index: Int,
        progress: Float? = null,
        onLongClick: (() -> Unit)? = null,
    ) {
        Box(modifier = Modifier.itemEntrance(index, entrance)) {
            PosterCard(
                title = series.name,
                imageUrl = borrowedArt(vm, series.artRef(), series.poster),
                // No year — see [MoviePoster].
                progress = progress,
                modifier = cardFocusModifier(row, index),
                // The detail screen lands on the part-watched episode's
                // resume action.
                onClick = { onOpenSeries(series) },
                onLongClick = onLongClick,
                onFocus = {
                    noteFocus(row, rowIndex, index)
                    vm.prefetchEpisodes(series)
                },
            )
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Pinned, fixed-height hero: rows scroll beneath it, so the focused
        // card's identity never scrolls itself off the screen — captionless
        // posters lean on this title. Fixed height so a plotless hero doesn't
        // bounce the shelf positions.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(HOME_HERO_HEIGHT),
        ) {
            HomeHeroSlot(shownHero)
        }
        LazyColumn(
        state = columnState,
        verticalArrangement = Arrangement.spacedBy(24.dp),
        // The list spends the gutter as well as its rows. A vertical list
        // clips 30dp outside its own sides, so rows bleeding the full 40
        // were still sliced 10dp short of the panel's edge.
        contentPadding = PaddingValues(start = ShelfBleed, end = ShelfBleed, bottom = 32.dp),
        modifier = Modifier
            .shelfRingRoom(ShelfBleed)
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                // UP from the first row goes to the top navigation.
                //
                // It used to be consumed and go NOWHERE: the hero above takes
                // no focus, and the geometric search escaped to the nav rail,
                // where dwell-select then switched the whole screen. Both
                // halves of that are gone — there is no dwell, and the thing
                // above the shelves is now a header the viewer can see. UP
                // toward something visible has to reach it, or the header is
                // only reachable by BACK, which is the drawer's habit
                // surviving into a design that no longer needs it.
                //
                // Still an explicit request rather than geometry, and still
                // consumed either way: with nothing above to reach, UP at the
                // top of your shelves must not fall through and scroll them.
                if (event.type == KeyEventType.KeyDown &&
                    event.key == Key.DirectionUp && focusedRow == 0
                ) {
                    toTopNav?.invoke()
                    true
                } else false
            },
    ) {
        // Emitted straight from rowKeys, so a shelf's position in this list IS
        // its index in rowKeys.
        //
        // The two used to be written out separately, and they disagreed:
        // rowKeys ran live -> movies -> shows with "Recently added" trailing,
        // while the items below put "Recently added" third and "Recent
        // channels" last. A card reported its row as rowKeys.indexOf(key) and
        // the snap then scrolled to the item AT that position — so focusing
        // Recently added (third on screen, seventh in rowKeys) scrolled the
        // list to the last row and left focus somewhere above the viewport,
        // which read as the page refusing to scroll past that shelf. One list
        // cannot disagree with itself.
        // Keyed by the shelf's IDENTITY, which for a genre row is the genre and
        // not the slot it happens to occupy. Keyed on the slot alone, Comedy
        // overtaking Mystery for slot A inherits Mystery's LazyRow — its
        // remembered scroll offset and its focusRestorer target — so the new
        // shelf opens somewhere in the middle of itself.
        itemsIndexed(rowKeys, key = { _, row -> shelfKey(row, genreShelves) }) { rowIndex, row ->
            val shelf = Modifier
                .focusGroup()
                .focusRequester(rowRequesters.getValue(row))
            when (row) {
                HomeRow.Continue -> Column {
                    SectionTitle("Continue watching")
                    LazyRow(
                        modifier = shelf.focusRestorer().shelfRingRoom(ShelfBleed),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(horizontal = ShelfBleed),
                    ) {
                        itemsIndexed(
                            continueRow,
                            key = { _, card ->
                                when (card) {
                                    is ContinueCard.MovieCard -> "m:${card.movie.id}"
                                    is ContinueCard.SeriesCard -> "s:${card.series.id}"
                                }
                            },
                        ) { index, card ->
                            when (card) {
                                is ContinueCard.MovieCard -> MoviePoster(
                                    card.movie, row, rowIndex, index, card.progress,
                                    onLongClick = {
                                        menu = HomeMenu.ResumedMovie(card.movie)
                                    },
                                )
                                is ContinueCard.SeriesCard -> SeriesPoster(
                                    card.series, row, rowIndex, index, card.progress,
                                    onLongClick = { menu = HomeMenu.ResumedSeries(card.series) },
                                )
                            }
                        }
                    }
                }
                HomeRow.LiveSport -> Column {
                    // One grammar for every heading on this screen: what is in
                    // the row, in plain words, and no " · " suffix. This said
                    // "Live sport · on now", which says the same thing twice
                    // and in two registers, while the row beside it said
                    // "Recent channels" and showed what was on now with no
                    // suffix at all. The cards already carry a programme line
                    // and a progress bar; that is what says "on now", and the
                    // heading only has to say what these are.
                    SectionTitle("Live games")
                    LazyRow(
                        modifier = shelf.focusRestorer().shelfRingRoom(ShelfBleed),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(horizontal = ShelfBleed),
                    ) {
                        // Keyed on the MATCH, not on the slot carrying it.
                        // The rows are folded by fixture now, and which of
                        // several slots wins that fold can change on a
                        // minute's tick as siblings enter and leave the
                        // window — a changed key disposes the card, and a
                        // disposed card drops the focus that was on it.
                        // The match is what the viewer is looking at either
                        // way, so it is what identifies the card.
                        itemsIndexed(
                            liveSport,
                            key = { _, f -> SportsParser.fixtureKey(f.event) },
                        ) { index, fixture ->
                            Box(modifier = Modifier.itemEntrance(index, entrance)) {
                                // A fixture card, not a channel card. The
                                // slot is a pipe: its logo is the PACK's, so
                                // three matches on one pack drew one picture
                                // three times, and its name is marketing text
                                // that truncated before it reached the
                                // fixture. The clubs are what the card is for.
                                SportShelfCard(
                                    event = fixture.event,
                                    progress = fixture.progress(sportMinute),
                                    modifier = cardFocusModifier(row, index),
                                    onClick = {
                                        vm.playEvent(
                                            fixture.event.streamId,
                                            fixture.event.alternates,
                                            fixture.event.title,
                                            skyOnly = com.agoro.tv.data.isNflPrimeTime(
                                                fixture.event.league,
                                                fixture.event.startMs,
                                            ),
                                        )
                                        onPlay()
                                    },
                                    onFocus = { noteFocus(row, rowIndex, index) },
                                )
                            }
                        }
                    }
                }
                HomeRow.Favorites -> Column {
                    SectionTitle("Favorites")
                    LazyRow(
                        modifier = shelf.focusRestorer().shelfRingRoom(ShelfBleed),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(horizontal = ShelfBleed),
                    ) {
                        itemsIndexed(favoritesRow, key = { _, c -> c.id }) { index, channel ->
                            ChannelTile(favoritesRow, row, rowIndex, index, channel)
                        }
                    }
                }
                HomeRow.Recents -> Column {
                    SectionTitle("Recent channels")
                    LazyRow(
                        modifier = shelf.focusRestorer().shelfRingRoom(ShelfBleed),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(horizontal = ShelfBleed),
                    ) {
                        itemsIndexed(recentsRow, key = { _, c -> c.id }) { index, channel ->
                            ChannelTile(recentsRow, row, rowIndex, index, channel)
                        }
                    }
                }
                HomeRow.StarterMovies -> Column {
                    SectionTitle("Movies")
                    LazyRow(
                        modifier = shelf.focusRestorer().shelfRingRoom(ShelfBleed),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(horizontal = ShelfBleed),
                    ) {
                        itemsIndexed(starterMovies, key = { _, m -> m.id }) { index, movie ->
                            MoviePoster(
                                movie, row, rowIndex, index,
                                onLongClick = { menu = HomeMenu.CatalogMovie(movie) },
                            )
                        }
                    }
                }
                HomeRow.StarterSeries -> Column {
                    SectionTitle("Series")
                    LazyRow(
                        modifier = shelf.focusRestorer().shelfRingRoom(ShelfBleed),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(horizontal = ShelfBleed),
                    ) {
                        itemsIndexed(starterSeries, key = { _, x -> x.id }) { index, series ->
                            SeriesPoster(
                                series, row, rowIndex, index,
                                onLongClick = { menu = HomeMenu.CatalogSeries(series) },
                            )
                        }
                    }
                }
                HomeRow.Acclaimed -> Column {
                    // Not "Top films": the panel ships a rating with no vote
                    // count beside it, so this is a band rather than a chart
                    // and the heading should not claim otherwise. See
                    // ACCLAIM_FLOOR.
                    SectionTitle("Highly rated films")
                    LazyRow(
                        modifier = shelf.focusRestorer().shelfRingRoom(ShelfBleed),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(horizontal = ShelfBleed),
                    ) {
                        itemsIndexed(acclaimed, key = { _, m -> m.id }) { index, movie ->
                            MoviePoster(
                                movie, row, rowIndex, index,
                                onLongClick = { menu = HomeMenu.CatalogMovie(movie) },
                            )
                        }
                    }
                }
                HomeRow.GenreA, HomeRow.GenreB, HomeRow.GenreC -> {
                    val slot = GENRE_SLOTS.indexOf(row)
                    val shelfData = genreShelves.getOrNull(slot)
                    if (shelfData != null) Column {
                        // "Drama series", not "Drama". The genre alone sat
                        // between "Highly rated films" and a row of channels
                        // without saying which of the two it was — and these
                        // shelves are always shows. Appended here rather than
                        // built into the shelf, because the genre is the
                        // row's IDENTITY: it keys the LazyColumn item and the
                        // focus anchor that rides on it.
                        SectionTitle("${shelfData.first} series")
                        LazyRow(
                            modifier = shelf.focusRestorer().shelfRingRoom(ShelfBleed),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(horizontal = ShelfBleed),
                        ) {
                            itemsIndexed(shelfData.second, key = { _, x -> x.id }) { index, series ->
                                SeriesPoster(
                                    series, row, rowIndex, index,
                                    onLongClick = { menu = HomeMenu.CatalogSeries(series) },
                                )
                            }
                        }
                    }
                }
                HomeRow.New -> Column {
                    // What the provider added, not what the world released —
                    // `added` is an import date, and a shelf headed "New
                    // releases" over a 2011 film is the kind of small lie that
                    // costs an app its credibility.
                    SectionTitle("Recently added")
                    LazyRow(
                        modifier = shelf.focusRestorer().shelfRingRoom(ShelfBleed),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(horizontal = ShelfBleed),
                    ) {
                        itemsIndexed(
                            recentlyAdded,
                            key = { _, card ->
                                when (card) {
                                    is CatalogCard.MovieCard -> "m:${card.movie.id}"
                                    is CatalogCard.SeriesCard -> "s:${card.series.id}"
                                }
                            },
                        ) { index, card ->
                            when (card) {
                                is CatalogCard.MovieCard -> MoviePoster(
                                    card.movie, row, rowIndex, index,
                                    onLongClick = { menu = HomeMenu.CatalogMovie(card.movie) },
                                )
                                is CatalogCard.SeriesCard -> SeriesPoster(
                                    card.series, row, rowIndex, index,
                                    onLongClick = { menu = HomeMenu.CatalogSeries(card.series) },
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
    menu?.let { open ->
        HomeContextMenu(
            vm = vm,
            menu = open,
            favorites = favorites,
            onPlay = onPlay,
            onOpenMovie = onOpenMovie,
            onOpenSeries = onOpenSeries,
            favoritesRow = favoritesRow,
            onRemove = { removalPending[0] = true },
            onDismiss = {
                // Arm the return first, then unmount: the effect above runs
                // in the frame the menu leaves and finds the flag set.
                returnFocusPending[0] = true
                menu = null
            },
        )
    }
}

/**
 * The header reads the hero in a scope of its own, so a debounced hero swap
 * recomposes the header and nothing else — not the tab, its rows or the
 * cards in them.
 *
 * Home draws its own rather than sharing the browse grids' hero, because the
 * two describe different things. A browse hero captions a poster the viewer is
 * already looking at; Home's captions whatever kind of card focus is on, and
 * on most landings that is a live channel — where the thing being offered is
 * the PROGRAMME, and the channel name is only where it is. So this one has a
 * second line, and it spends the height on it rather than on a synopsis.
 *
 * Three slots, and never four, because the whole column has to fit
 * [HOME_HERO_HEIGHT]:
 *
 *  - the title, 36dp;
 *  - one line under it, 32dp: the programme on live television, and on a
 *    catalogue title nothing (it has none), which frees the slot for a single
 *    line of synopsis at the bottom instead;
 *  - the chips, 40dp with their spacer.
 *
 * 108dp either way. A Box of fixed height does not clip, so a fourth line
 * would paint over the first shelf heading rather than being cut off.
 */
@Composable
private fun HomeHeroSlot(hero: State<HomeHero?>) {
    val shown = hero.value ?: return
    androidx.compose.animation.AnimatedContent(
        targetState = shown,
        transitionSpec = {
            androidx.compose.animation.fadeIn(
                androidx.compose.animation.core.tween(
                    NuxMotion.EmphasizedMs, easing = NuxMotion.StandardEasing,
                )
            ) togetherWith androidx.compose.animation.fadeOut(
                androidx.compose.animation.core.tween(
                    NuxMotion.FastMs, easing = NuxMotion.ExitEasing,
                )
            )
        },
        label = "homeHero",
    ) { current ->
        // The corner is [TabMark]'s while the bar is retracted.
        Column(Modifier.padding(end = com.agoro.tv.ui.theme.TAB_MARK_RESERVE)) {
            Text(
                text = current.info.title,
                style = MaterialTheme.typography.headlineMedium,
                color = NuxColors.OnSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (current.line != null) {
                Spacer(Modifier.height(4.dp))
                // Not a chip. This is what is ON — the one line a viewer
                // landing on Home reads to decide whether to press OK — and it
                // spent months at chip size between "Live" and a quality
                // badge, which is where a tag belongs and content does not.
                Text(
                    text = current.line,
                    style = MaterialTheme.typography.titleMedium,
                    color = NuxColors.OnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (current.info.chips.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Accent by VALUE, not by position. Gold used to mean
                    // whatever happened to be first, which was the year on a
                    // detail page and the kind ("Movie", "Show") on a browse
                    // tab — one colour saying two things on adjacent screens.
                    // [HeroInfo.accentChip] now names the chip that earns it,
                    // and Home has to ask the same question the other heroes do.
                    current.info.chips.take(4).forEach { chip ->
                        MetaChip(chip, accent = chip == current.info.accentChip)
                    }
                }
            }
            // Only where the second line is empty, which is every catalogue
            // hero and no live one. One line, because there is room for one:
            // the rest of a synopsis is the detail page's to tell.
            if (current.line == null) {
                val plot = remember(current.info.plot) {
                    com.agoro.tv.data.PlotText.preferred(current.info.plot)
                }
                if (!plot.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = plot,
                        style = MaterialTheme.typography.bodyMedium,
                        color = NuxColors.OnSurfaceDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 620.dp),
                    )
                }
            }
        }
    }
}
/**
 * The actions a Home card carries beyond OK. Channels borrow Live TV's
 * vocabulary word for word — the same channel must not offer "Add to
 * favorites" on one screen and "Star" on another.
 */
@Composable
private fun HomeContextMenu(
    vm: MainViewModel,
    menu: HomeMenu,
    favorites: Set<String>,
    onPlay: () -> Unit,
    onOpenMovie: (Movie) -> Unit,
    onOpenSeries: (Series) -> Unit,
    /** The Favorites shelf's list, so a channel menu can tell whether un-starring empties its card's slot. */
    favoritesRow: List<LiveChannel>,
    /**
     * The action chosen takes the card the menu was opened on off its shelf.
     * Called before [onDismiss], so the return of focus can step off the
     * card before the shelf drops it.
     */
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    when (menu) {
        is HomeMenu.Channel -> {
            val isFav = menu.channel.isFavorite(favorites)
            ContextMenu(
                title = menu.channel.displayName,
                // No "Play", and it used to lead. Holding OK to reach a menu
                // whose first item is what a short press already does is the
                // rule this file states at the top, broken on the one card
                // that gets a menu at all — and leading with it put the two
                // actions a viewer held OK FOR in second and third place.
                actions = listOf(
                    MenuAction(if (isFav) "Remove from favorites" else "Add to favorites") {
                        // Un-starring removes the card only from the
                        // Favorites shelf; on Recents it stays where it is.
                        if (isFav && menu.row === favoritesRow) onRemove()
                        vm.toggleFavorite(menu.channel)
                    },
                    // Destructive: it takes the channel off every shelf and
                    // out of the guide, and nothing on this screen undoes it.
                    MenuAction("Hide this channel", destructive = true) {
                        onRemove()
                        vm.toggleHidden(menu.channel)
                    },
                ),
                onDismiss = onDismiss,
            )
        }

        // The two Continue watching menus read alike, because the shelf shows
        // one kind of thing: something part-watched. Details for what it is,
        // Clear progress to take it off the shelf. Resume and Start over used
        // to sit here for films and could not for shows — which episode a
        // series card means is a question only the detail screen can answer —
        // so the same hold on two neighbouring cards offered different
        // actions. Details reaches Resume/Start over in one more press, and
        // OK on the card goes straight there.
        is HomeMenu.ResumedMovie -> ContextMenu(
            title = menu.movie.name,
            actions = listOf(
                MenuAction("Details") { onOpenMovie(menu.movie) },
                // Destructive only in the sense that it cannot be undone from
                // here; nothing is deleted but the bookmark. Named as the
                // series page names the same act — one call, one word.
                MenuAction("Mark as unwatched", destructive = true) {
                    onRemove()
                    vm.forgetResume(menu.movie.url)
                },
            ),
            onDismiss = onDismiss,
        )

        is HomeMenu.CatalogMovie -> ContextMenu(
            title = menu.movie.name,
            actions = listOf(
                MenuAction("Play") { vm.playMovie(menu.movie); onPlay() },
                MenuAction("Details") { onOpenMovie(menu.movie) },
                // Home only. The film keeps its place in Movies and in search,
                // and Settings offers these back in one go.
                MenuAction("Not interested", destructive = true) {
                    onRemove()
                    vm.hideFromHome("m:${menu.movie.id}")
                },
            ),
            onDismiss = onDismiss,
        )

        is HomeMenu.CatalogSeries -> ContextMenu(
            title = menu.series.name,
            actions = listOf(
                // No "Play": which episode that means lives on the series
                // screen, the same reason Continue watching does not offer it.
                MenuAction("Details") { onOpenSeries(menu.series) },
                MenuAction("Not interested", destructive = true) {
                    onRemove()
                    vm.hideFromHome("s:${menu.series.id}")
                },
            ),
            onDismiss = onDismiss,
        )

        is HomeMenu.ResumedSeries -> ContextMenu(
            title = menu.series.name,
            actions = listOf(
                MenuAction("Details") { onOpenSeries(menu.series) },
                MenuAction("Mark as unwatched", destructive = true) {
                    onRemove()
                    vm.forgetSeriesResume(menu.series)
                },
            ),
            onDismiss = onDismiss,
        )
    }
}



/**
 * Home while its shelves are still being built: the hero band and two rows of
 * cards, at the heights the real ones occupy, so nothing moves when they land.
 *
 * Widths are unequal on purpose — a row of identical blocks reads as a
 * pattern, where uneven ones read as words and pictures waiting to arrive.
 * The same sweep [CatalogueSkeleton] uses, held as State and read in the draw
 * lambda so the animation never recomposes this column.
 */
@Composable
private fun HomeSkeleton() {
    val motion = rememberInfiniteTransition(label = "homeSkeleton")
    val sweep = motion.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(1_500, easing = LinearEasing),
            RepeatMode.Restart,
        ),
        label = "sweep",
    )
    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier.fillMaxWidth().height(HOME_HERO_HEIGHT),
            contentAlignment = Alignment.CenterStart,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SkeletonBar(width = 300.dp, height = 24.dp, sweep = sweep)
                SkeletonBar(width = 180.dp, height = 16.dp, sweep = sweep)
            }
        }
        repeat(2) { row ->
            SkeletonBar(
                width = if (row == 0) 150.dp else 190.dp,
                height = 18.dp,
                sweep = sweep,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            Row(
                modifier = Modifier.padding(bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                listOf(232.dp, 232.dp, 232.dp, 232.dp, 232.dp).forEach { width ->
                    SkeletonBar(
                        width = width,
                        height = 130.dp,
                        sweep = sweep,
                        shape = NuxShape.Card,
                    )
                }
            }
        }
    }
}
