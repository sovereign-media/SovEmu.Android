package media.sovereign.sovemu.core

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
