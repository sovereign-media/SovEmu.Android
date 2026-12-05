package media.sovereign.sovemu.core

import kotlin.math.roundToInt
import kotlin.random.Random

// The menus' music as the server lists it (`menuMusic`): no client ships its own tracks. Each URL
// is signed and expires (`SovEmu__Assets__UrlHours`, a day by default), so the list is read again
// once it is an hour old, before the music starts again.

/**
 * A track the menus play: its id stays the same while its signed [url] is renewed. Its [title] and
 * [artist] come from its file's name (`Song_Title(Artist).mp3`); without an artist, the title is
 * the name itself.
 */
data class MenuTrack(
    val id: String,
    val url: String,
    val title: String = id,
    val artist: String? = null,
) {
    /** The artist the now-playing toast names: none when blank. */
    val shownArtist: String? get() = artist?.trim()?.takeIf { it.isNotEmpty() }
}

/**
 * The music's volume, as every client keeps it: 0 to 1, moved in steps of 5%, three quarters until
 * the player picks one. Music itself plays by default only on a TV.
 */
object MusicVolume {
    const val DEFAULT = 0.75f
    const val STEP = 0.05f

    /** [volume] as the player can hear it: within 0 to 1, and the default for an unusable one. */
    fun clamp(volume: Float): Float = if (volume.isNaN()) DEFAULT else volume.coerceIn(0f, 1f)

    /** [volume] moved [steps] steps of [STEP] (negative: quieter), onto the steps' grid. */
    fun step(volume: Float, steps: Int): Float =
        clamp(((clamp(volume) / STEP).roundToInt() + steps) * STEP)

    /** What the slider shows: "75%". */
    fun label(volume: Float): String = "${(clamp(volume) * 100).roundToInt()}%"
}

/** How old the list may get before it is read again. */
const val MENU_TRACKS_MAX_AGE_MS = 60 * 60 * 1000L

/** The server's list of tracks, and whether it is time to read it again. */
class MenuTracks(
    private val clock: () -> Long,
    private val maxAgeMs: Long = MENU_TRACKS_MAX_AGE_MS,
) {
    var tracks: List<MenuTrack> = emptyList()
        private set
    private var readAt: Long? = null

    /** Never read, or read [maxAgeMs] ago or more (its URLs may be close to expiring). */
    fun stale(): Boolean = readAt?.let { clock() - it >= maxAgeMs } ?: true

    /** Reads it again at the next chance (every track failed: the URLs may have expired). */
    fun forget() {
        tracks = emptyList()
        readAt = null
    }

    /**
     * Takes the list just read. True when it names the same tracks as before (only their URLs
     * renewed): the player keeps its place and order, rather than starting over.
     */
    fun update(fresh: List<MenuTrack>): Boolean {
        val same =
            tracks.isNotEmpty() && fresh.map { it.id }.toSet() == tracks.map { it.id }.toSet()
        tracks = fresh
        readAt = clock()
        return same
    }
}

/**
 * How many other tracks play, at least, before one plays again (with fewer tracks than that and
 * one more, as many as there are).
 */
const val MENU_TRACKS_APART = 2

/**
 * [ids] in a shuffled order whose first tracks keep [MENU_TRACKS_APART] from the ones played last
 * ([recent], oldest first): none plays again until that many others have. With [first] (a track
 * already playing as a round begins), the order starts with it. Every track is in it once.
 */
fun spacedShuffle(
    ids: List<String>,
    recent: List<String>,
    random: Random = Random,
    first: String? = null,
): List<String> {
    val apart = minOf(MENU_TRACKS_APART, ids.size - 1)
    val out = listOfNotNull(first?.takeIf { it in ids }).toMutableList()
    val pool = ids.filter { it !in out }.shuffled(random).toMutableList()
    while (pool.isNotEmpty()) {
        // The pool is shuffled, so its first track that may play is a random one of those that may.
        // What played last, then this order so far ([first] may be in both: once, as the latest).
        val near = if (apart >
            0
        ) {
            (recent.filter { it !in out } + out).takeLast(apart)
        } else {
            emptyList()
        }
        val i = pool.indexOfFirst { it !in near }
        out += pool.removeAt(maxOf(i, 0))
    }
    return out
}

/** The tracks played last, oldest first, once [id] has started. */
fun List<String>.played(id: String): List<String> =
    (filter { it != id } + id).takeLast(MENU_TRACKS_APART)
