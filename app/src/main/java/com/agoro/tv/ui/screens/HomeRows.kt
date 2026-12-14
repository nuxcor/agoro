package com.agoro.tv.ui.screens

import com.agoro.tv.MainViewModel
import com.agoro.tv.data.ArtworkUrl
import com.agoro.tv.data.Category
import com.agoro.tv.data.ContentBundle
import com.agoro.tv.data.EpgProgram
import com.agoro.tv.data.LiveChannel
import com.agoro.tv.data.Movie
import com.agoro.tv.data.QualityTag
import com.agoro.tv.data.Series
import com.agoro.tv.data.TextNorm

/**
 * The Home lounge's row contents, as pure functions so the joins and their
 * ordering rules are unit-testable. The composable only renders what these
 * return.
 */

/** One card in the Continue Watching row, newest first. */
internal sealed interface ContinueCard {
    val progress: Float?

    data class MovieCard(val movie: Movie, override val progress: Float?) : ContinueCard
    data class SeriesCard(val series: Series, override val progress: Float?) : ContinueCard
}

/**
 * Joins resume positions with the bundle. [resumePositions] decodes from a
 * JSON LinkedHashMap, so key order is insertion order — oldest first; walked
 * reversed here so the row reads newest-first. A series appears once, at the
 * position of its most recently watched episode. URLs that resolve to nothing
 * (a movie gone from the playlist, an episode played before origins were
 * recorded) are skipped silently.
 *
 * Takes the catalogue's maps, not its lists: this used to `associateBy` the
 * 23,000-title movie list on every call, and it was called in composition on
 * every bundle publish. [CatalogIndex] builds those maps once.
 */
internal fun buildContinueWatching(
    movieByUrl: Map<String, Movie>,
    seriesById: Map<String, Series>,
    episodeOrigins: Map<String, String>,
    resumePositions: Map<String, Long>,
    resumeProgress: Map<String, Float>,
    /**
     * Episode url → when it finished; see [com.agoro.tv.data.PlayerPrefs.watchedAt].
     *
     * A show whose episode the viewer FINISHED belongs in this row — that is
     * the moment they are most likely to want the next one — but finishing is
     * exactly what deletes a resume position, so before this the show simply
     * dropped out. Films are the opposite and are deliberately not read from
     * here: a finished film is finished, and putting it back would be the row
     * refusing to let anything go.
     */
    watchedAt: Map<String, Long> = emptyMap(),
    /**
     * Series id → its episode count when last played; see [newestFinishBySeries].
     * What takes a show OFF the row once it has been watched through.
     */
    seriesSizes: Map<String, Int> = emptyMap(),
    limit: Int = 20,
): List<ContinueCard> {
    val seenSeries = HashSet<String>()
    return buildList {
        // Part-way through first, newest first. A thing the viewer is in the
        // middle of is a stronger call to action than one they finished, and
        // positions carry no timestamp to interleave the two by anyway —
        // their recency is the map's own insertion order.
        for (url in resumePositions.keys.toList().asReversed()) {
            if (size >= limit) break
            val movie = movieByUrl[url]
            if (movie != null) {
                add(ContinueCard.MovieCard(movie, resumeProgress[url]))
                continue
            }
            val fromSeries = episodeOrigins[url]?.let { seriesById[it] } ?: continue
            if (seenSeries.add(fromSeries.id)) {
                add(ContinueCard.SeriesCard(fromSeries, resumeProgress[url]))
            }
        }
        if (size >= limit || watchedAt.isEmpty()) return@buildList
        // Then the shows whose last episode ran to the end, most recently
        // finished first. No progress bar: the episode behind the card is
        // done, and a full bar would say "nearly finished" about a show the
        // viewer is in the middle of. Which episode comes next is the series
        // page's answer — the episode list is fetched per show and is not
        // known here.
        for ((seriesId, _) in newestFinishBySeries(watchedAt, episodeOrigins, seriesSizes)) {
            if (size >= limit) break
            if (seriesId in seenSeries) continue
            val show = seriesById[seriesId] ?: continue
            seenSeries.add(seriesId)
            add(ContinueCard.SeriesCard(show, null))
        }
    }
}

/**
 * Series id → when its most recently finished episode finished, newest first —
 * excluding the shows there is nothing left to watch of.
 *
 * Both shelves that surface a finished show — Home's Continue watching row and
 * the Shows tab's own — need exactly this, and had it written out twice. A
 * recency cutoff or a cap would have been added to one of them.
 *
 * The exclusion is the second half of the same defect the end card fixed. A
 * show earns its place here by having had an episode FINISHED, which is also
 * what a viewer does to the last episode of the last season — so a show
 * watched through to its end sat at the head of Continue watching forever,
 * offering to carry on something with nothing left to carry on with. Netflix
 * drops a title from the row on its last episode; so does this.
 *
 * [seriesSizes] is what makes that knowable off the series page, where the
 * episode list is: it holds how many episodes each show had when the player
 * was last handed it. A show with no entry is one not played since that began
 * being recorded, and it is KEPT — absence means "don't know", never "nothing
 * left". Watch marks outnumbering the recorded size (a season removed by the
 * provider, a re-run) counts as seen out too, which is why this compares on
 * `>=` rather than equality.
 */
internal fun newestFinishBySeries(
    watchedAt: Map<String, Long>,
    episodeOrigins: Map<String, String>,
    seriesSizes: Map<String, Int> = emptyMap(),
): List<Pair<String, Long>> {
    if (watchedAt.isEmpty()) return emptyList()
    // How many episodes of each show have been finished, and when the most
    // recent of them was. One pass over a map already in memory.
    val finished = HashMap<String, Int>()
    val newest = HashMap<String, Long>()
    for ((url, at) in watchedAt) {
        val seriesId = episodeOrigins[url] ?: continue
        finished[seriesId] = (finished[seriesId] ?: 0) + 1
        newest[seriesId] = maxOf(newest[seriesId] ?: 0L, at)
    }
    return newest.asSequence()
        .filter { (seriesId, _) ->
            val size = seriesSizes[seriesId] ?: return@filter true
            (finished[seriesId] ?: 0) < size
        }
        .map { it.key to it.value }
        .sortedByDescending { it.second }
        .toList()
}

/** One card in a plain catalogue row — Recently added, and the day-one shelves. */
internal sealed interface CatalogCard {
    data class MovieCard(val movie: Movie) : CatalogCard
    data class SeriesCard(val series: Series) : CatalogCard
}

/**
 * Films and box sets the provider most recently put in its library, newest
 * first. Built from Xtream's `added`/`last_modified`, so an M3U playlist — and
 * a panel that leaves the field blank — simply has no such row rather than one
 * ordered by nothing.
 *
 * [minimum] guards against the half-populated case: a shelf carrying two cards
 * next to shelves carrying twenty reads as a bug, and "recently added" drawn
 * from three timestamps isn't telling the truth about the library anyway.
 */
internal fun buildRecentlyAdded(
    movies: List<Movie>,
    series: List<Series>,
    limit: Int = 20,
    minimum: Int = 4,
    /**
     * Titles the viewer said "Not interested" to, skipped INSIDE the walk.
     *
     * Filtered after the cut — which is where this used to happen, at the
     * call site — hiding a title just left a hole: the row went 20, 19, 18
     * beside shelves of 24, with hundreds of newer titles queued behind it.
     * Every other shelf here filters before it takes, and Catalog's own doc
     * states the rule. `dated` still counts hidden titles, so [minimum] keeps
     * meaning "this playlist carries dates" rather than "enough survived".
     */
    hidden: Set<String> = emptySet(),
): List<CatalogCard> {
    // Bounded insertion rather than sorting the catalogue. This walks every
    // title it is given — the whole dated catalogue, 20,000 on an ordinary
    // playlist — to keep twenty of them, so the old "pair up all of them,
    // sort all of them, take 20" cost both a full n log n and an allocation
    // per dated title. It runs off the main thread now (see [buildCatalog]),
    // but a walk that allocates nothing for the titles it rejects is still
    // the difference between a pass over 20,000 longs and 20,000 objects.
    //
    // Ties keep insertion order (the scan stops at the first entry that is
    // not strictly older), so movies still precede series at an identical
    // timestamp exactly as the stable sort left them.
    val topAdded = ArrayList<Long>(limit)
    val topCards = ArrayList<CatalogCard>(limit)
    var dated = 0

    /**
     * Where [added] would sit in the top list, or -1 when it would not make
     * it. Asked BEFORE the card exists: building the card first meant one
     * allocation per dated title in the catalogue for the twenty that were
     * kept, and on a playlist where every film carries a date that was the
     * whole catalogue.
     */
    fun slotFor(added: Long): Int {
        dated++
        if (topCards.size == limit && added <= topAdded[limit - 1]) return -1
        var at = topCards.size
        while (at > 0 && topAdded[at - 1] < added) at--
        return if (at >= limit) -1 else at
    }

    fun insert(at: Int, added: Long, card: CatalogCard) {
        topAdded.add(at, added)
        topCards.add(at, card)
        if (topCards.size > limit) {
            topAdded.removeAt(limit)
            topCards.removeAt(limit)
        }
    }

    movies.forEach { m ->
        val added = m.addedMs ?: return@forEach
        val at = slotFor(added)
        if (at >= 0 && movieHomeKey(m) !in hidden) insert(at, added, CatalogCard.MovieCard(m))
    }
    series.forEach { s ->
        val added = s.addedMs ?: return@forEach
        val at = slotFor(added)
        if (at >= 0 && seriesHomeKey(s) !in hidden) insert(at, added, CatalogCard.SeriesCard(s))
    }
    if (dated < minimum) return emptyList()
    return topCards
}

/**
 * How a title is named in the hidden-from-Home set.
 *
 * The catalogue id, not the stream url: a url carries the provider's stream id
 * and those get re-issued, so a title that came back under a new id would
 * quietly reappear on Home after being dismissed.
 */
internal fun movieHomeKey(movie: Movie) = "m:${movie.id}"
internal fun seriesHomeKey(series: Series) = "s:${series.id}"

// --- The catalogue index ----------------------------------------------------

/**
 * The open catalogue, indexed once per bundle.
 *
 * Built off the main thread by [MainViewModel.catalog]; Home, Movies and
 * Shows read it instead of walking the bundle themselves. Each of the three
 * used to re-derive its own view in composition: two filterNot passes over
 * the 23,000-title catalogue for the parental lock, an associateBy over it
 * for Continue watching, a filter over it on every category switch and a
 * sort of it for "Recently added" — on the main thread, and again on every
 * bundle publish and every return to the tab. Indexed once, a category is a
 * map lookup and a resumed film is one.
 */
internal class CatalogIndex(
    /**
     * The bundle this was built from. Screens compare by IDENTITY: the index
     * lands a beat after the bundle, and one built from the previous bundle
     * is not theirs to draw.
     */
    val bundle: ContentBundle,
    /** Categories outside the parental lock, in playlist order. */
    val movieCategories: List<Category>,
    val seriesCategories: List<Category>,
    /**
     * Titles outside locked categories, in playlist order, one card per
     * title at its best rung; see [foldVariants]. Every list on this index
     * is folded — only [movieByUrl] still knows the variants, because a
     * resume position points at the exact stream that was played.
     */
    val movies: List<Movie>,
    val series: List<Series>,
    val movieByUrl: Map<String, Movie>,
    val seriesById: Map<String, Series>,
    /**
     * Category id → its titles, folded. Anything filed under a category the
     * playlist never declared sits under [VOD_MORE], so it stays reachable.
     *
     * Folded per category, not once across the catalogue: a film the
     * provider filed under two categories belongs on both shelves, and it
     * is only a duplicate when it appears twice on the SAME one.
     */
    val moviesByCategory: Map<String, List<Movie>>,
    val seriesByCategory: Map<String, List<Series>>,
    /**
     * The titles added recently AND released recently, newest first — the
     * "Recently added" category in full; see [isRecentRelease] for why the
     * second half is there.
     */
    val newMovies: List<Movie>,
    val newSeries: List<Series>,
    /**
     * Genre → its titles, and the genre names worth a chip, alphabetically.
     *
     * Alphabetical rather than by size on purpose: the strip is something a
     * viewer walks along, and a chip that moves because a category grew is a
     * chip they have to look for every time.
     *
     * Empty for movies on a provider that does not send a genre with its VOD
     * listing — which is this one, today. The strip simply grows no genre
     * chips then, the same way "Continue watching" stays away until there is
     * something in it; run tools/manifest/enrich_vod.py and they appear.
     */
    val movieGenres: List<String>,
    val seriesGenres: List<String>,
    val moviesByGenre: Map<String, List<Movie>>,
    val seriesByGenre: Map<String, List<Series>>,
)

/**
 * How many titles a genre needs before it is worth a chip of its own.
 *
 * The provider's genre strings are free text and the long tail is one-offs —
 * a single film filed "Sport / Talk" earns a chip that leads to itself. The
 * titles are still reachable from their category and from search.
 */
internal const val GENRE_MIN_TITLES = 8

/**
 * How many genre shelves Home carries. Three: enough that the page has
 * something to browse below the personal rows, few enough that it does not
 * turn into the Series tab with extra steps.
 */
internal const val HOME_GENRE_SHELVES = 3

/**
 * How many titles a "Continue watching" shelf carries. Home's row has always
 * had a limit; the tabs' own shelves were bounded only by however many resume
 * positions existed, which stopped being a bound once a FINISHED episode
 * could hold a show there too.
 */
internal const val CONTINUE_SHELF_LIMIT = 20

/**
 * The chip a genre is shown under, when it is not shown under its own name.
 *
 * The provider writes seventeen genres and that is too many to walk along on a
 * remote, so the strip carries ten. Two kinds of entry, and no third:
 *
 *  - **The same genre spelled twice.** "Drame" is twelve French-language shows
 *    that would otherwise sit beside Drama's four and a half thousand as if it
 *    were a different thing. (Typos and single strays — "Mistery", "DRama" —
 *    need no entry: casing is folded by [genreKey] and [GENRE_MIN_TITLES]
 *    keeps the rest off the strip.)
 *
 *  - **A stray or a near-synonym folded into its parent.** Soap (67),
 *    Western (52), Talk (42) and Podcast (25) each earn a chip that leads
 *    almost nowhere; War & Politics (177) is what Action & Adventure already
 *    means on a listings panel; and Kids (319) and Family (462) are one chip
 *    everywhere else in television.
 *
 * Romance was in that list and came out of it on 2026-09-04, asked for by
 * name. It was the thinnest chip on the strip that morning — ten series, nine
 * after variants fold — because the panel writes TMDB's sixteen TELEVISION
 * genres and TMDB has no Romance among them: it is a movie genre there, so
 * Crash Landing on You, Bridgerton and Queen of Tears all arrive filed Drama.
 * The manifest puts it back from TMDB keywords, off the tmdb id the panel
 * ships with each series, and the chip now carries 607.
 *
 * What is deliberately NOT folded: nothing above a thousand titles loses its
 * own chip. Crime (1,648) and Mystery (1,067) are the tempting pair and they
 * stay apart — merging them would be the strip deciding for a viewer who
 * already knows which one they want. Animation (717) stays out of Kids &
 * Family for a different reason: a good deal of it is anime and adult
 * animation, and filing that under Kids says something untrue about it.
 */
private val GENRE_FOLD = mapOf(
    // one genre, two spellings
    "drame" to "Drama",
    // The panel writes a show's genres in the language of the list it came
    // from, so the strip ran Comedia, Comedy, Commedia, Komödie: 5,600 tags
    // sitting in chips of their own, missing from the genre they belong to.
    "dramma" to "Drama",
    "dram" to "Drama",
    "comedia" to "Comedy",
    "commedia" to "Comedy",
    "comédie" to "Comedy",
    "komödie" to "Comedy",
    "komedie" to "Comedy",
    "komedi" to "Comedy",
    "crimen" to "Crime",
    "krimi" to "Crime",
    "misdaad" to "Crime",
    "suç" to "Crime",
    "misterio" to "Mystery",
    "mistero" to "Mystery",
    "mysterie" to "Mystery",
    "mystère" to "Mystery",
    "animación" to "Animation",
    "animazione" to "Animation",
    "animatie" to "Animation",
    "documental" to "Documentary",
    "documentaire" to "Documentary",
    "documentario" to "Documentary",
    "documentário" to "Documentary",
    "dokumentarfilm" to "Documentary",
    "familia" to "Kids & Family",
    "familie" to "Kids & Family",
    "famiglia" to "Kids & Family",
    "familial" to "Kids & Family",
    "science-fiction & fantastique" to "Sci-Fi & Fantasy",
    "bilim kurgu & fantazi" to "Sci-Fi & Fantasy",
    // strays and near-synonyms
    "soap" to "Drama",
    "western" to "Action & Adventure",
    "war & politics" to "Action & Adventure",
    "talk" to "Documentary",
    "podcast" to "Documentary",
    "kids" to "Kids & Family",
    "family" to "Kids & Family",
)

/**
 * The genres in one provider genre string, normalised.
 *
 * Multi-genre titles arrive as one field with a separator that is not agreed
 * on: this panel writes "Animation / Comedy / Sci-Fi & Fantasy" for series and
 * the movie enrichment writes commas. Split on both, and keep "Sci-Fi &
 * Fantasy" whole — the ampersand is part of a name, not a separator.
 *
 * Case is folded for GROUPING and the first spelling seen wins the label,
 * because the provider is not consistent about it: "Drama" and "DRama" are one
 * genre spelled twice, and left apart the stray spelling takes titles with it
 * out of the chip a viewer actually presses. Genres are then folded onto the
 * chip that carries them; see [GENRE_FOLD].
 */
internal fun splitGenres(raw: String?): List<String> =
    raw?.split('/', ',')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?.map { g -> GENRE_FOLD[g.lowercase()] ?: g }
        // After the fold, and this is load-bearing: a show tagged
        // "Kids / Family" — or "Drama / Romance" — now names one chip twice,
        // and without this it would be indexed under it twice and appear in
        // that grid as two identical posters.
        ?.distinctBy { it.lowercase() }
        .orEmpty()

/** The key two spellings of one genre share; see [splitGenres]. */
internal fun genreKey(genre: String): String = genre.lowercase()

/**
 * The rating band a shelf of well-reviewed films is drawn from.
 *
 * Both ends matter, and the top one more than the bottom. The panel's ratings
 * are TMDB's vote average with no vote COUNT beside them, so the head of the
 * list is not the best films in the catalogue — it is the ones almost nobody
 * has scored. Counted on this catalogue: 309 titles sit at a flat 10.0 and
 * they are festival shorts and single-vote obscurities, while 7.8 to 8.5 holds
 * Pulp Fiction, The Return of the King, GoodFellas, Forrest Gump, Across the
 * Spider-Verse. A shelf headed "highly rated" that opens on a film nobody has
 * heard of is worse than no shelf.
 *
 * The floor keeps the row from running out into merely-average titles when the
 * band above it is thin.
 */
internal const val ACCLAIM_FLOOR = 7.4
internal const val ACCLAIM_CEILING = 8.7

/** How many titles a catalogue shelf carries. */
internal const val SHELF_LENGTH = 24

/**
 * The films worth a shelf of their own, best first.
 *
 * This exists because Home's film row was `movies.take(20)` — the first twenty
 * titles in the order the provider happened to list them, which is the whole of
 * "the rows feel random". Nothing about that order means anything: it is the
 * panel's insertion sequence.
 *
 * Ties break on recency rather than on playlist order, so a shelf of equally
 * rated films leads with the ones that arrived most recently instead of the
 * ones that were imported first.
 */
internal fun acclaimedMovies(
    movies: List<Movie>,
    hidden: Set<String> = emptySet(),
    limit: Int = SHELF_LENGTH,
): List<Movie> = movies.asSequence()
    .filter { it.rating != null && it.rating in ACCLAIM_FLOOR..ACCLAIM_CEILING }
    .filter { it.poster != null }
    .filterNot { movieHomeKey(it) in hidden }
    .sortedWith(compareByDescending<Movie> { it.rating }.thenByDescending { it.addedMs ?: 0L })
    .take(limit)
    .toList()

/**
 * A genre's shows, best first.
 *
 * A genre shelf is a browsing surface rather than a chart, so unlike
 * [acclaimedMovies] it does not drop what it cannot rank — everything in the
 * genre is eligible and the order is what changes. What it will not do is LEAD
 * with a score nobody gave: series ratings on this panel are coarse, whole and
 * half points with 244 shows at a flat 10.0, and a shelf that sorts on the raw
 * number opens on the same unvoted obscurities every time.
 *
 * So a rating above the band is treated as no rating at all rather than as the
 * best one. It sorts with the unrated, at the end, where recency orders it.
 */
internal fun genreShelf(
    shows: List<Series>,
    hidden: Set<String> = emptySet(),
    limit: Int = SHELF_LENGTH,
): List<Series> = shows.asSequence()
    .filter { it.poster != null }
    .filterNot { seriesHomeKey(it) in hidden }
    .sortedWith(
        compareByDescending<Series> { it.rating?.takeIf { r -> r <= ACCLAIM_CEILING } ?: 0.0 }
            .thenByDescending { it.addedMs ?: 0L }
    )
    .take(limit)
    .toList()

/**
 * The order every browsable shelf on Home is built in: a believable rating
 * first, recency behind it.
 *
 * The same comparator [genreShelf] sorts on, lifted out because the fallback
 * starter rows need it too. Playlist order — which is what those rows used —
 * is the panel's insertion sequence and means nothing at all; it is the whole
 * of "the rows feel random". A rating above [ACCLAIM_CEILING] counts as no
 * rating rather than as the best one, for the reason [genreShelf] states: the
 * top of this panel's scale is unvoted obscurities.
 *
 * Unlike the curated shelves this drops nothing. A fallback row exists for the
 * playlist that has no ratings and no artwork to rank by, so a filter on
 * either would empty the one row that was there to stop Home being empty.
 */
internal fun <T> List<T>.byAcclaimThenRecency(
    rating: (T) -> Double?,
    added: (T) -> Long?,
): List<T> = sortedWith(
    compareByDescending<T> { rating(it)?.takeIf { r -> r <= ACCLAIM_CEILING } ?: 0.0 }
        .thenByDescending { added(it) ?: 0L }
)

/**
 * The genres big enough to lead a Home shelf, biggest first.
 *
 * Home shows a fixed few and the browse tab shows them all, so this only has
 * to answer "which ones". Sorted by how much is behind them, because a shelf
 * the viewer can scroll for a while is worth more on a home screen than an
 * alphabetically-first one with nine titles in it.
 */
internal fun topGenres(
    genres: List<String>,
    byGenre: Map<String, List<Series>>,
    count: Int = Int.MAX_VALUE,
): List<String> = genres
    .sortedWith(compareByDescending<String> { byGenre[genreKey(it)]?.size ?: 0 }.thenBy { it })
    .take(count)

/**
 * How many years back a release still reads as new: this year and last.
 *
 * A film from late last year reaches streaming this year; anything older
 * reaching the row is the panel's doing, not the studio's.
 */
internal const val RECENT_RELEASE_YEARS = 1

/**
 * Whether a title's release year is recent enough for "Recently added".
 *
 * The provider's `added` is the panel's import time, not the film's release.
 * A provider bulk-importing a back-catalogue dates a thousand 1990s films
 * today, and a row ordered on `added` alone then reads "Recently added:
 * Speed, Twister, Ghostbusters II" — which is not what anyone opening that
 * row wanted to know. So the row asks both questions: added recently, and
 * released this year or last. A title with no year at all is out too — an
 * unscraped import is exactly the shape of a bulk dump, and "new" cannot be
 * claimed for a title that cannot say when it is from.
 *
 * The cost is honest: a genuinely new addition of an old classic, or a new
 * season landing on a long-running show (series carry the show's year, not
 * the season's), stays out of this one row. Both are still in their
 * categories, in search, and in Continue watching once played.
 */
internal fun isRecentRelease(year: Int?, nowYear: Int): Boolean =
    year != null && year >= nowYear - RECENT_RELEASE_YEARS

internal fun currentYear(): Int = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)

/**
 * One entry per (title, year), keeping the best advertised quality.
 *
 * Providers list the same title several times — a 4K rung beside an HD one,
 * an SD copy beside both — each a distinct stream with its own id. Live has
 * always folded those ([QualityTag.mergeBestQuality]); VOD folded only
 * "Recently added", so every category grid, every genre chip and the All
 * view showed the pile, with the 4K copy and the SD copy sitting next to
 * each other as two cards. Worse, whichever one the playlist happened to
 * list first is the one a viewer reached for.
 *
 * The survivor keeps the FIRST variant's POSITION, so whatever order the
 * caller built — playlist order, newest-added first — is untouched; the
 * fold changes only which stream the card at that spot opens. A list with
 * nothing to fold is returned as itself, so the common case allocates
 * nothing and a screen keying a remember on the list still sees the same
 * instance across rebuilds.
 *
 * The title is compared case- and space-insensitively. [Movie.name] and
 * [Series.name] are already the cleaned title, with the quality token and
 * the year stripped into their own fields ([ContentClassifier.cleanTitle]),
 * so "Title 4K" and "Title HD" reduce to one key. The year disambiguates a
 * remake from its original — two different films that share a name are both
 * kept — and an unknown year folds with an unknown year, which for a
 * catalogue that repeats a title is what it almost always means.
 *
 * Ranked by [QualityTag.rank], which puts an unknown quality BELOW SD: a
 * variant whose name never said what it was loses to one that did, and only
 * wins when it is the sole copy. Ties keep the first, so a fold decides
 * nothing it has no evidence for — and where the year is unknown too, a tie
 * keeps BOTH, because then nothing at all distinguishes a second rung of one
 * show from a second show of the same name.
 *
 * The survivor keeps its own STREAM and borrows the group's best ARTWORK. The
 * two do not come from the same place: the panel hands its top rung a poster
 * from a mirror that paints "4K UltraHD" and a gold "8K" onto every image it
 * serves, while the HD rung of the same title — folded away, invisible, and
 * about to be discarded — carries TMDB's clean one. Winning the quality
 * ranking is what put the badged poster on screen, so the fold that caused it
 * is where it is cheapest to undo: no network, no key, no second pass over
 * the catalogue, and it covers 399 series and 1,085 films on this panel.
 * Only ever upward — a clean poster is never traded for a badged one.
 */
internal inline fun <T> List<T>.foldVariants(
    name: (T) -> String,
    year: (T) -> Int?,
    quality: (T) -> String?,
    poster: (T) -> String?,
    withPoster: (T, String) -> T,
    withYear: (T, Int) -> T,
    /**
     * The panel's own id for a copy, and what the survivor is handed for
     * every copy folded away behind it.
     *
     * A folded copy is not a duplicate of the survivor's CONTENT, only of its
     * name. Measured against a live panel: of eighteen duplicated series,
     * six disagreed about how many episodes they carried, and the highest
     * rung held the most in only two of those six. "Scrubs" is nine episodes
     * under one prefix and a hundred and eighty-two under another. Folding on
     * the rung alone and discarding the rest would therefore HIDE episodes a
     * viewer could previously have found by opening the other copy — so the
     * ids come with, and [ContentRepository.episodesFor] reads them all.
     */
    xtreamId: (T) -> Int?,
    withSiblings: (T, List<Int>) -> T,
): List<T> {
    if (size < 2) return this
    // Key -> where its survivor sits in [out], so a better rung can replace
    // the one standing there without a second pass or a list per group.
    val at = HashMap<String, Int>(size * 2)
    // Key -> the best unbadged poster anyone in the group had, survivor or
    // not. Collected on the way past, because the variant carrying it is
    // usually the one the fold is in the middle of discarding.
    val clean = HashMap<String, String>()
    val out = ArrayList<T>(size)
    // Parallel to [out]: which group each survivor belongs to, so the artwork
    // pass below can find its group without re-deriving the key.
    val keyOf = ArrayList<String>(size)
    // Parallel too: the name alone, for the second pass, which groups across
    // years rather than within one.
    val nameOf = ArrayList<String>(size)
    // Parallel too: every panel id folded away behind each survivor.
    val sibs = ArrayList<MutableList<Int>>(size)
    for (item in this) {
        val releaseYear = year(item)
        val bare = name(item).trim().lowercase(java.util.Locale.ROOT)
        val key = bare + "|" + (releaseYear ?: 0)
        poster(item)?.takeIf { it.isNotBlank() && !ArtworkUrl.isDoctored(it) }
            ?.let { if (key !in clean) clean[key] = it }
        val held = at[key]
        if (held == null) {
            at[key] = out.size
            out.add(item)
            keyOf.add(key)
            nameOf.add(bare)
            sibs.add(ArrayList())
            continue
        }
        val challenger = QualityTag.rank(quality(item))
        val standing = QualityTag.rank(quality(out[held]))
        when {
            // The displaced copy is still a copy: its id joins the survivor's
            // siblings rather than leaving with it.
            challenger > standing -> {
                xtreamId(out[held])?.let { sibs[held].add(it) }
                out[held] = item
            }
            challenger < standing -> xtreamId(item)?.let { sibs[held].add(it) }
            // Same name, same year, same rung: a duplicate listing.
            releaseYear != null -> xtreamId(item)?.let { sibs[held].add(it) }
            // Same name, same rung, and NO year on either — there is nothing
            // here that says these are one title. The provider strips region
            // tags into the cleaned name, so "The Office (US)" and "The
            // Office (UK)" arrive as one name with no year between them, and
            // folding would take a whole show off the shelf. The key keeps
            // pointing at the first, so a genuine 4K rung arriving later
            // still upgrades it.
            else -> {
                out.add(item)
                keyOf.add(key)
                nameOf.add(bare)
                sibs.add(ArrayList())
            }
        }
    }
    // The YEAR pass, before the artwork one, because it decides which items
    // are still in [out] to be repainted.
    //
    // The pass above keys on name AND year, so it can only fold copies that
    // agree about the year — and this provider's copies routinely do not.
    // "Trash Truck" arrives four times as `NF - Trash Truck`,
    // `NF - Trash Truck (US)` twice and `EN - Trash Truck (2020) (US)`: one
    // show, but three of them carry no year, so they key apart from the fourth
    // and survive it. Measured over the panel's own 8,598 series, 879 titles
    // were still duplicated after the first pass, covering 1,785 entries.
    //
    // A copy with NO year is not a different show, it is the same show with
    // less metadata — but only when there is exactly one show it could be.
    // "Dynasty" is the case that proves it: the panel carries 2017, 1981 and a
    // yearless copy, and the first two are genuinely different programmes. Two
    // candidates means the yearless one cannot be placed, so it is left where
    // it is rather than guessed onto one of them.
    //
    // And a name with no year-bearing copy at all is untouched, which is what
    // keeps "The Office (US)" and "The Office (UK)" — both yearless, both
    // stripped of the tag that told them apart — as two shows.
    run {
        val byName = HashMap<String, MutableList<Int>>()
        for (i in out.indices) byName.getOrPut(nameOf[i]) { ArrayList() }.add(i)
        val drop = HashSet<Int>()
        for ((_, idx) in byName) {
            if (idx.size < 2) continue
            val yeared = idx.filter { year(out[it]) != null }
            if (yeared.size != 1) continue
            val anchor = yeared.single()
            val anchorYear = year(out[anchor]) ?: continue
            // The best rung in the whole group still wins, exactly as it does
            // above — the fold decides which STREAM a viewer gets, and that
            // was never the year's business. Ties keep the dated copy, which
            // is the one with something to say.
            var keep = anchor
            for (i in idx) {
                if (QualityTag.rank(quality(out[i])) > QualityTag.rank(quality(out[keep]))) keep = i
            }
            if (year(out[keep]) == null) out[keep] = withYear(out[keep], anchorYear)
            for (i in idx) if (i != keep) {
                // The whole discarded copy comes with its own siblings: a
                // three-pack show folded in two steps must not lose the copy
                // that was folded in the first.
                xtreamId(out[i])?.let { sibs[keep].add(it) }
                sibs[keep].addAll(sibs[i])
                drop.add(i)
            }
        }
        if (drop.isNotEmpty()) {
            val kept = ArrayList<T>(out.size - drop.size)
            val keptKeys = ArrayList<String>(out.size - drop.size)
            val keptSibs = ArrayList<MutableList<Int>>(out.size - drop.size)
            for (i in out.indices) if (i !in drop) {
                kept.add(out[i]); keptKeys.add(keyOf[i]); keptSibs.add(sibs[i])
            }
            out.clear(); out.addAll(kept)
            keyOf.clear(); keyOf.addAll(keptKeys)
            sibs.clear(); sibs.addAll(keptSibs)
        }
    }

    // The artwork pass. Separate, and after: which variant survives is not
    // known until the whole list has been walked, and a poster handed to a
    // survivor that is then replaced by a better rung would be lost with it.
    var repainted = false
    for (i in out.indices) {
        val better = clean[keyOf[i]] ?: continue
        val had = poster(out[i])
        if (had.isNullOrBlank() || ArtworkUrl.isDoctored(had)) {
            out[i] = withPoster(out[i], better)
            repainted = true
        }
    }
    // The siblings pass, last, because every earlier one can still change
    // which item is standing in a slot.
    var adopted = false
    for (i in out.indices) {
        val ids = sibs[i]
        if (ids.isEmpty()) continue
        val mine = xtreamId(out[i])
        val distinct = ids.distinct().filter { it != mine }
        if (distinct.isEmpty()) continue
        out[i] = withSiblings(out[i], distinct)
        adopted = true
    }
    return if (out.size == size && !repainted && !adopted) this else out
}

/** [foldVariants] over films; see there for the rule. */
internal fun List<Movie>.foldMovieVariants(): List<Movie> =
    foldVariants({ it.name }, { it.year }, { it.quality }, { it.poster },
        { m, art -> m.copy(poster = art) }, { m, y -> m.copy(year = y) },
        // A film is one stream, so there is nothing behind it to keep.
        { null }, { m, _ -> m })

/** [foldVariants] over box sets; see there for the rule. */
internal fun List<Series>.foldSeriesVariants(): List<Series> =
    foldVariants({ it.name }, { it.year }, { it.quality }, { it.poster },
        { s, art -> s.copy(poster = art) }, { s, y -> s.copy(year = y) },
        { it.xtreamId ?: it.id.removePrefix("series:").toIntOrNull() },
        { s, ids -> s.copy(siblingIds = ids) })

internal fun buildCatalogIndex(
    bundle: ContentBundle,
    nowYear: Int = currentYear(),
    isLockedCategory: (String) -> Boolean,
): CatalogIndex {
    val lockedMovieIds = bundle.movieCategories
        .filter { isLockedCategory(it.name) }.mapTo(HashSet()) { it.id }
    val lockedSeriesIds = bundle.seriesCategories
        .filter { isLockedCategory(it.name) }.mapTo(HashSet()) { it.id }
    val movieCategories =
        if (lockedMovieIds.isEmpty()) bundle.movieCategories
        else bundle.movieCategories.filterNot { it.id in lockedMovieIds }
    val seriesCategories =
        if (lockedSeriesIds.isEmpty()) bundle.seriesCategories
        else bundle.seriesCategories.filterNot { it.id in lockedSeriesIds }
    // The bundle's own lists when nothing is locked, so a screen that keys a
    // remember on the list sees the same instance across rebuilds.
    val movies =
        if (lockedMovieIds.isEmpty()) bundle.movies
        else bundle.movies.filterNot { it.categoryId in lockedMovieIds }
    val series =
        if (lockedSeriesIds.isEmpty()) bundle.series
        else bundle.series.filterNot { it.categoryId in lockedSeriesIds }

    // One pass per list builds all three indexes; three passes over 23,000
    // titles is the kind of thing that is fine on a desktop and not on an A53.
    val knownMovieCategories = movieCategories.mapTo(HashSet()) { it.id }
    val movieByUrl = HashMap<String, Movie>(movies.size * 2)
    val moviesByCategory = HashMap<String, ArrayList<Movie>>()
    val moviesByGenre = HashMap<String, ArrayList<Movie>>()
    val movieGenreLabels = HashMap<String, String>()
    val newMovies = ArrayList<Movie>()
    for (movie in movies) {
        movieByUrl[movie.url] = movie
        val category = movie.categoryId?.takeIf { it in knownMovieCategories } ?: VOD_MORE
        moviesByCategory.getOrPut(category) { ArrayList() }.add(movie)
        for (g in splitGenres(movie.genre)) {
            genreKey(g).let { k -> if (k !in movieGenreLabels) movieGenreLabels[k] = g }
            moviesByGenre.getOrPut(genreKey(g)) { ArrayList() }.add(movie)
        }
        if (movie.addedMs != null && isRecentRelease(movie.year, nowYear)) newMovies.add(movie)
    }
    // Stable: titles the provider dated identically keep playlist order.
    newMovies.sortByDescending { it.addedMs }

    val knownSeriesCategories = seriesCategories.mapTo(HashSet()) { it.id }
    val seriesById = HashMap<String, Series>(series.size * 2)
    val seriesByCategory = HashMap<String, ArrayList<Series>>()
    val seriesByGenre = HashMap<String, ArrayList<Series>>()
    val seriesGenreLabels = HashMap<String, String>()
    val newSeries = ArrayList<Series>()
    for (show in series) {
        seriesById[show.id] = show
        val category = show.categoryId?.takeIf { it in knownSeriesCategories } ?: VOD_MORE
        seriesByCategory.getOrPut(category) { ArrayList() }.add(show)
        for (g in splitGenres(show.genre)) {
            genreKey(g).let { k -> if (k !in seriesGenreLabels) seriesGenreLabels[k] = g }
            seriesByGenre.getOrPut(genreKey(g)) { ArrayList() }.add(show)
        }
        if (show.addedMs != null && isRecentRelease(show.year, nowYear)) newSeries.add(show)
    }
    newSeries.sortByDescending { it.addedMs }

    // One card per title, at its best rung — everywhere, not only in
    // "Recently added". Folded per SHELF rather than once over the
    // catalogue: a film filed under two categories belongs on both, and a
    // single global fold would take it off one of them. Within any one list
    // it now appears once, and the card opens the 4K copy rather than
    // whichever rung the playlist happened to name first. See [foldVariants].
    //
    // Done here, off the main thread with the rest of the index, so no
    // screen pays for it per category switch — the folds are linear and the
    // buckets were already built.
    val foldedMovies = movies.foldMovieVariants()
    val foldedSeries = series.foldSeriesVariants()
    val foldedMoviesByCategory = moviesByCategory.mapValues { it.value.foldMovieVariants() }
    val foldedSeriesByCategory = seriesByCategory.mapValues { it.value.foldSeriesVariants() }
    val foldedMoviesByGenre = moviesByGenre.mapValues { it.value.foldMovieVariants() }
    val foldedSeriesByGenre = seriesByGenre.mapValues { it.value.foldSeriesVariants() }

    return CatalogIndex(
        bundle = bundle,
        movieCategories = movieCategories,
        seriesCategories = seriesCategories,
        movies = foldedMovies,
        series = foldedSeries,
        // Keyed on EVERY variant's url, folded-away ones included: a resume
        // position was recorded against the stream the viewer actually
        // played, and folding a shelf must not lose them their place in it.
        movieByUrl = movieByUrl,
        seriesById = seriesById,
        moviesByCategory = foldedMoviesByCategory,
        seriesByCategory = foldedSeriesByCategory,
        newMovies = newMovies.foldMovieVariants(),
        newSeries = newSeries.foldSeriesVariants(),
        // Counted on the folded lists: a genre earns a chip on how many
        // titles it holds, not on how many times the provider listed them.
        movieGenres = foldedMoviesByGenre.keys
            .filter { foldedMoviesByGenre.getValue(it).size >= GENRE_MIN_TITLES }
            .map { movieGenreLabels.getValue(it) }
            .sorted(),
        seriesGenres = foldedSeriesByGenre.keys
            .filter { foldedSeriesByGenre.getValue(it).size >= GENRE_MIN_TITLES }
            .map { seriesGenreLabels.getValue(it) }
            .sorted(),
        moviesByGenre = foldedMoviesByGenre,
        seriesByGenre = foldedSeriesByGenre,
    )
}

/**
 * The personal shelves over a [CatalogIndex]: what was resumed, what was
 * just added, what a day-one viewer is greeted with. Cheap joins, but they
 * re-run on every resume-position write — once every few seconds of
 * playback — so they live beside the index rather than in composition.
 */
internal class Catalog(
    val index: CatalogIndex,
    /** Home's Continue watching row, newest first. */
    val continueWatching: List<ContinueCard>,
    /** Home's Recently added shelf, with "Not interested" titles removed. */
    val recentlyAdded: List<CatalogCard>,
    /**
     * The fallback rows: empty once the viewer has resumed anything, and empty
     * on any catalogue whose curated shelf ([acclaimedMovies] for films,
     * [genreShelves] for shows) stands up. Filtered before the cut, or hiding a
     * title would leave a gap in the row rather than pulling the next one up
     * into it. See [buildCatalog] for why they are a fallback and not the
     * day-one greeting they started as.
     */
    val starterMovies: List<Movie>,
    val starterSeries: List<Series>,
    /**
     * Home's permanent catalogue shelves — the ones that are there whether or
     * not anything has been watched.
     *
     * Before these, Home after your first film was Continue watching, your
     * channels and Recently added, and nothing else: every row was a record of
     * what you had already done. There was nothing to BROWSE, which is what a
     * home screen is mostly for.
     */
    val acclaimedMovies: List<Movie>,
    /** Heading -> that genre's shows. Ordered; see [topGenres]. */
    val genreShelves: List<Pair<String, List<Series>>>,
    /** Resumed films, newest first — the Movies tab's Continue watching. */
    val resumedMovies: List<Movie>,
    /** Series id → progress of its most recently watched episode. */
    val seriesProgress: Map<String, Float?>,
    /** Series with a watched episode, newest first — the Shows tab's Continue watching. */
    val resumedSeries: List<Series>,
)

internal fun buildCatalog(
    index: CatalogIndex,
    resumePositions: Map<String, Long>,
    resumeProgress: Map<String, Float>,
    episodeOrigins: Map<String, String>,
    hiddenTitles: Set<String>,
    /** Episode url → when it finished; see [buildContinueWatching]. */
    watchedAt: Map<String, Long> = emptyMap(),
    /** Series id → its episode count when last played; see [newestFinishBySeries]. */
    seriesSizes: Map<String, Int> = emptyMap(),
    starterLength: Int = STARTER_ROW_LENGTH,
): Catalog {
    val continueWatching = buildContinueWatching(
        index.movieByUrl, index.seriesById, episodeOrigins, resumePositions, resumeProgress,
        watchedAt = watchedAt, seriesSizes = seriesSizes,
    )
    // Resume positions run oldest-first; both resumed lists read newest-first,
    // like Home's shelf — not playlist order.
    val newestFirst = resumePositions.keys.toList().asReversed()
    val resumedMovies = newestFirst.mapNotNull { index.movieByUrl[it] }

    // Series id → progress of the most recently watched episode. Insertion
    // order is oldest-first; the last write wins, so the newest episode's
    // progress is what the poster shows.
    val seriesProgress = HashMap<String, Float?>()
    for (url in resumePositions.keys) {
        val seriesId = episodeOrigins[url] ?: continue
        seriesProgress[seriesId] = resumeProgress[url]
    }
    val fromOrigins = newestFirst.mapNotNull { episodeOrigins[it] }.distinct()
        .mapNotNull { index.seriesById[it] }
    // M3U series carry their episodes inline, so a watched episode can be
    // found without an origin record. Read from seriesById, which is every
    // show: index.series is FOLDED, so a variant that lost the fold would
    // take its own episodes' resume positions off this shelf with it.
    val fromEpisodes = index.seriesById.values.filter { show ->
        show.id !in seriesProgress &&
            show.episodes?.any { it.url in resumePositions } == true
    }
    // And the shows whose last episode finished, which have no position left
    // to be found by — the Shows tab's own Continue watching had the same
    // hole as Home's row. Newest finish first, and never one already listed.
    //
    // Capped, unlike the two lists above. Those are bounded by the 200 resume
    // positions; the watch history holds 2,000 marks, so without this a
    // viewer who has finished an episode of 150 shows got a 150-card
    // "Continue watching" shelf — which is a library, not a shortcut.
    val listed = (fromOrigins + fromEpisodes).mapTo(HashSet()) { it.id }
    val fromFinished = newestFinishBySeries(watchedAt, episodeOrigins, seriesSizes)
        .asSequence()
        .mapNotNull { (seriesId, _) -> seriesId.takeIf { it !in listed }?.let { index.seriesById[it] } }
        .take((CONTINUE_SHELF_LIMIT - listed.size).coerceAtLeast(0))
        .toList()

    val recentlyAdded = buildRecentlyAdded(index.newMovies, index.newSeries, hidden = hiddenTitles)
    // The curated shelves, built before the starter rows because what the
    // starter rows are for is the playlist these cannot cover.
    val acclaimed = acclaimedMovies(index.movies, hiddenTitles)
    // Rank, then build, then KEEP, then cut — in that order. Cutting to
    // three first and filtering after meant a thin genre deleted its slot
    // instead of yielding it: [topGenres] ranks on the raw bucket, while
    // [genreShelf] then drops what has no artwork or has been hidden, so a
    // third-placed genre with nine shows and three missing posters left Home
    // with two shelves while a forty-strong genre sat unused behind it.
    //
    // A sequence, so the walk stops at the third shelf that stands up rather
    // than sorting every genre in the catalogue. This runs on every
    // resume-position write.
    val genres = topGenres(index.seriesGenres, index.seriesByGenre)
        .asSequence()
        .map { genre ->
            genre to genreShelf(index.seriesByGenre[genreKey(genre)].orEmpty(), hiddenTitles)
        }
        .filter { it.second.size >= GENRE_MIN_TITLES }
        .take(HOME_GENRE_SHELVES)
        .toList()

    // The starter rows, and they are a fallback now rather than a day-one
    // greeting.
    //
    // They were `movies.take(20)` — the provider's insertion order, which
    // means nothing — and they sat ABOVE the curated shelves, so day-one Home
    // opened on an arbitrary slice of the catalogue with the shelves that were
    // actually chosen for it below the fold. On any ordinary playlist
    // "Highly rated films" and the three genre shelves say everything these
    // were there to say, and better, so these stand down for them.
    //
    // What they still answer is the playlist those shelves come up empty on: a
    // panel that ships no ratings, or an M3U with no genres, would otherwise
    // greet a new viewer with a home screen that has nothing on it but
    // channels. Each row retires against its OWN counterpart — films against
    // the acclaimed shelf, shows against the genre shelves — because a
    // catalogue can easily carry one and not the other.
    //
    // Ordered, not sliced: whatever is kept is ranked the same way the curated
    // shelves rank, so even the fallback is not playlist order. The sort walks
    // the whole catalogue, which is why it sits inside the branch that almost
    // never runs.
    val watchedCatalogue = continueWatching.isNotEmpty()
    val starterMovies =
        if (watchedCatalogue || acclaimed.isNotEmpty()) emptyList()
        else index.movies
            .filterNot { movieHomeKey(it) in hiddenTitles }
            .byAcclaimThenRecency({ it.rating }, { it.addedMs })
            .take(starterLength)
    val starterSeries =
        if (watchedCatalogue || genres.isNotEmpty()) emptyList()
        else index.series
            .filterNot { seriesHomeKey(it) in hiddenTitles }
            .byAcclaimThenRecency({ it.rating }, { it.addedMs })
            .take(starterLength)

    return Catalog(
        index = index,
        continueWatching = continueWatching,
        recentlyAdded = recentlyAdded,
        starterMovies = starterMovies,
        starterSeries = starterSeries,
        acclaimedMovies = acclaimed,
        genreShelves = genres,
        resumedMovies = resumedMovies,
        seriesProgress = seriesProgress,
        resumedSeries = fromOrigins + fromEpisodes + fromFinished,
    )
}

/**
 * What Home's hero draws: a [HeroInfo] plus the one line the shared model has
 * no place for.
 *
 * [line] is the programme on a live channel. It used to ride in `chips`,
 * between "Live" and a quality badge, which made the thing a viewer is
 * actually being offered the smallest text in the header and one tag among
 * three. A chip is for a short tag; a programme title is content and gets a
 * line of its own.
 *
 * A wrapper rather than a field on [HeroInfo] because the browse grids and
 * search share that model and neither has a second line to draw.
 */
internal data class HomeHero(val info: HeroInfo, val line: String? = null)

/**
 * The hero a focused channel tile projects: the current programme when the
 * guide knows it, just the channel otherwise. Poster and backdrop stay null —
 * a channel logo blown up to ambient art reads as a broken image, not a hero.
 *
 * The title is cleaned before it is shown. Broadcasters write their
 * accessibility flags into the XMLTV title, so the hero a viewer landing on
 * Home met most often read "**Visually Signed**The Highland Vet" — asterisks
 * and all — and the panel's own filler ("TV Guide unavailable") is not a
 * programme at all. See [TextNorm].
 *
 * No synopsis. The hero is 110dp and a channel spends it on the channel, the
 * programme and one chip; carrying a plot key nothing draws would also send
 * the screen to the guide table for text that has nowhere to go. The guide
 * screen is where a live synopsis lives.
 */
internal fun channelHero(channel: LiveChannel, nowNext: MainViewModel.NowNext?): HomeHero {
    val now = nowNext?.now
    val programme = now?.title
        ?.takeUnless { TextNorm.isProgrammePlaceholder(it) }
        ?.let { TextNorm.cleanProgrammeTitle(it) }
    // What the CARD cannot say. A channel card already prints the channel's
    // name and the programme on it, so a hero repeating both put the same two
    // strings twice on one screen, two inches apart, and added the word
    // "Live" — which the card says too. How much of it is left is the thing
    // only the hero has room for, and it is what a viewer standing on
    // Recents is deciding on.
    val remaining = now?.let { minutesLeft(it, System.currentTimeMillis()) }
    return HomeHero(
        HeroInfo(
            title = channel.displayName,
            poster = null,
            backdrop = null,
            // One chip, and never the quality tier: stream badges belong to
            // the player's button row, and with no SD in the app the tier only
            // ever said HD or FHD off text the panel writes for marketing.
            chips = listOf("Live"),
            plot = null,
        ),
        line = listOfNotNull(programme, remaining).joinToString("  ·  ").ifBlank { null },
    )
}

/**
 * "12 min left", or null when the clock cannot say it honestly.
 *
 * Null for a programme already over, for one that has not started, and for a
 * run so long that the number stops meaning anything — a 24-hour block on a
 * music channel is the guide filing a lack of listings, not a programme with
 * eleven hours to go.
 */
internal fun minutesLeft(program: EpgProgram, nowMs: Long): String? {
    if (nowMs !in program.startMs until program.endMs) return null
    val minutes = (program.endMs - nowMs) / 60_000L
    if (minutes < 1 || minutes > 240) return null
    return "$minutes min left"
}

/**
 * The hero a focused fixture projects: the MATCH, never the pipe.
 *
 * [channelHero] built this one too, and a PPV slot's display name is the
 * pack's marketing paragraph — the header read "Next | Liverpool vs. Atlético
 * Madrid | all | 09-09-2026 | 1…", pipes, filler word, date and all, cut off
 * mid-field by the one line it gets. Reported 2026-09-09 as "remove the ugly
 * NEXT LINE". The card two inches below it has said "Liverpool v Atletico
 * Madrid / Champions League" since the shelf was built, off the same fixture
 * this now reads.
 *
 * Two chips and no plot. The quality badge is deliberately absent: the card
 * two inches below already draws it, and it is read out of the same marketing
 * paragraph this exists to stop billing — [QualityTag] has no rule for "8K",
 * so tonight's "…| 8K EXCLUSIVE | US: SOCCER PPV 13" would have shown NO chip
 * while a slot advertising "FHD" showed one, and the repo has measured "8K
 * EXCLUSIVE" at 1080p30. A fixture has no synopsis either, and the guide entry
 * behind the slot is more of the same text, so the plot line stays empty
 * rather than filling with it.
 */
internal fun fixtureHero(fixture: LiveFixture, nowMs: Long = System.currentTimeMillis()): HomeHero =
    HomeHero(
        HeroInfo(
            title = fixture.event.title,
            poster = null,
            backdrop = null,
            chips = listOfNotNull("Live", fixture.event.league.takeIf { it.isNotBlank() }),
            plot = null,
        ),
        // The card under this one already prints the fixture and its
        // competition. How long it has been on does not fit on a card and is
        // the reason to press OK on this one rather than the next.
        line = fixture.event.startMs?.let { start ->
            val minutes = (nowMs - start) / 60_000L
            if (minutes in 1..240) "Started $minutes min ago" else null
        },
    )
