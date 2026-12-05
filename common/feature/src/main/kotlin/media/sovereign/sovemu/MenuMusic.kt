package media.sovereign.sovemu

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import media.sovereign.sovemu.core.MenuTrack
import media.sovereign.sovemu.core.MenuTracks
import media.sovereign.sovemu.core.MusicVolume
import media.sovereign.sovemu.core.attempt
import media.sovereign.sovemu.core.played
import media.sovereign.sovemu.core.spacedShuffle

/**
 * Background music for the menus: the server's tracks (`menuMusic`, signed `/media/music/…`
 * URLs; the app ships none), shuffled, one after another, reshuffled after the last, and never one
 * again until at least two others have played: across a reshuffle too, and across launches, since
 * the device remembers the last two (`spacedShuffle`). The player is handed that order rather
 * than making its own. Streamed through the API's HTTP client, so the server's proxy headers go
 * with them. Fades in when the
 * menus want it and out when they don't (a game starting, the app going to the background, the
 * switch turned off), keeping its place in the track. It gives way to other audio (the player's
 * audio focus: it pauses for a call, and ducks under a notification) and is silent with no tracks.
 * The list is read again before the music starts once it is an hour old, so no signed URL is used
 * past its expiry. Each track that starts is told to [onTrack], for the now-playing toast; one
 * playing again after a fade out is not. The list is only asked for with someone signed in, and is read afresh for each
 * account and server ([signedIn]). Main thread only.
 */
@OptIn(UnstableApi::class)
class MenuMusic(context: Context, private val api: SovEmuApi, private val scope: CoroutineScope) {
    private val list = MenuTracks(SystemClock::elapsedRealtime)
    private val prefs = context.getSharedPreferences("sovemu", Context.MODE_PRIVATE)

    /** The tracks played last, oldest first, kept on the device for the next launch. */
    private var recent: List<String> =
        prefs.getString(RECENT_KEY, null)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()

    /** The order the player is in, by track id. */
    private var order: List<String> = emptyList()
    private val context = context.applicationContext

    /**
     * The player, made when the music is first wanted with a list to play (after the server's
     * list arrives), not as the app starts: building one (renderers, threads) was main-thread
     * work in the activity's onCreate.
     */
    private var built: ExoPlayer? = null
    private val player: ExoPlayer get() = built ?: build().also { built = it }

    private fun build(): ExoPlayer = ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(api.client)))
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_GAME)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            // Gives way to other audio: pauses for a call, ducks under a notification.
            true,
        )
        .build()
        .apply {
            volume = 0f
            shuffleModeEnabled = true
            repeatMode = Player.REPEAT_MODE_ALL
            addListener(Listener())
        }
    private var wanted = false

    /** Whose list this is: the signed-in account and its server; null with nobody signed in. */
    private var account: String? = null

    /** Told each time a track starts. */
    var onTrack: (MenuTrack) -> Unit = {}

    /** The track last told to [onTrack]; null once it has ended, so the next one is told. */
    private var announced: String? = null
    private var fade: Job? = null
    private var reading: Job? = null

    /** Tracks that failed in a row: once every one has, the music waits for the list again. */
    private var failures = 0

    /** The player's chosen volume, 0 to 1: heard at once while a track plays. */
    var volume: Float = MusicVolume.DEFAULT
        set(value) {
            field = MusicVolume.clamp(value)
            if (!wanted || built == null) return
            fade?.cancel()
            player.volume = field
        }

    /** Whether the menus want music now: fades in or out to match. */
    fun play(on: Boolean) {
        if (on == wanted) return
        wanted = on
        if (on) resume() else fadeTo(0f, pause = true)
    }

    /**
     * Who is signed in now ([account], with its server; null: nobody). Another account or server
     * has its own tracks: the old list (its URLs signed for the old one) goes, and the new one is
     * read if the menus want music. Signing in is when the first list can be read at all: the
     * sign-in screens want music too, but the server lists it only to someone signed in.
     */
    fun signedIn(account: String?) {
        if (account == this.account) return
        this.account = account
        reading?.cancel()
        list.forget()
        failures = 0
        announced = null
        built?.clearMediaItems()
        if (wanted) resume()
    }

    /** Lets go of the player (the activity is going away). */
    fun release() {
        fade?.cancel()
        reading?.cancel()
        built?.release()
    }

    /** Plays, reading the server's list first when it is stale. */
    private fun resume() {
        if (!list.stale()) return start()
        if (account == null || reading?.isActive == true) return
        reading = scope.launch {
            // Signed out, or the server unreachable: no music, and the next resume asks again.
            val fresh = attempt { api.menuMusic() }.getOrNull() ?: return@launch
            val same = list.update(fresh)
            failures = 0
            if (same) {
                // Only the URLs renewed: the same place in the same track, from its new URL, and
                // the same order (setting the items shuffles them afresh).
                val playing = player.currentMediaItem?.mediaId
                val position = player.currentPosition
                player.setMediaItems(items(), indexOf(playing) ?: 0, position)
            } else {
                order = spacedShuffle(fresh.map { it.id }, recent)
                player.setMediaItems(items(), indexOf(order.first()) ?: 0, 0)
            }
            player.setShuffleOrder(shuffleOrder())
            player.prepare()
            if (wanted) start()
        }
    }

    private fun items() = list.tracks.map {
        MediaItem.Builder().setMediaId(it.id).setUri(it.url).build()
    }

    /** Where the track [id] is in [list]; null when it is not. */
    private fun indexOf(id: String?): Int? =
        list.tracks.indexOfFirst { it.id == id }.takeIf { it >= 0 }

    /** [order] as the player's shuffle order, over [list]'s indices. */
    private fun shuffleOrder() = ShuffleOrder.DefaultShuffleOrder(
        order.mapNotNull(::indexOf).toIntArray(),
        Random.nextLong(),
    )

    private fun start() {
        if (player.mediaItemCount == 0) return
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
        fadeTo(volume)
    }

    /**
     * Ramps the volume to [target] over [FADE_MS]; at silence, pauses (keeping its place) if
     * [pause].
     */
    private fun fadeTo(target: Float, pause: Boolean = false) {
        fade?.cancel()
        // Nothing made yet: nothing playing to fade.
        if (built == null && target == 0f) return
        fade = scope.launch {
            val from = player.volume
            val steps = 20
            for (i in 1..steps) {
                player.volume = from + (target - from) * i / steps
                delay(FADE_MS / steps)
            }
            // Stopped, not paused: a stopped player lets go of its decoder and audio output
            // (held through a whole game, before) and keeps its list and place; start()
            // prepares it again.
            if (pause && target == 0f) player.stop()
        }
    }

    /**
     * Tells [onTrack] of the track playing, unless it was told of it already: a list read again
     * with renewed URLs, or a fade back in after a game, goes on with the same track.
     */
    private fun announce() {
        if (!player.isPlaying) return
        val id = player.currentMediaItem?.mediaId ?: return
        if (id == announced) return
        val track = list.tracks.firstOrNull { it.id == id } ?: return
        announced = id
        recent = recent.played(id)
        prefs.edit().putString(RECENT_KEY, recent.joinToString("\n")).apply()
        onTrack(track)
    }

    private inner class Listener : Player.Listener {
        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            // The last track ended, or played through and starts again: a new song either way.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT ||
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
            ) {
                announced = null
            }
            announce()
            // Round to the first again: a new order for the next time through, starting with the
            // track it came round to, and keeping the ones before it apart.
            val first = player.currentTimeline.getFirstWindowIndex(true)
            val id = item?.mediaId
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                player.currentMediaItemIndex == first && id != null
            ) {
                order = spacedShuffle(order, recent.played(id), first = id)
                player.setShuffleOrder(shuffleOrder())
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) return
            failures = 0
            announce()
        }

        /**
         * A track that cannot play (removed from the server, its URL expired): the next one,
         * until every track has failed in a row; then the list is read again at the next resume.
         */
        override fun onPlayerError(error: PlaybackException) {
            failures++
            if (failures < player.mediaItemCount) {
                player.seekToNextMediaItem()
                player.prepare()
                if (wanted) player.play()
            } else {
                list.forget()
                player.clearMediaItems()
            }
        }
    }

    private companion object {
        const val RECENT_KEY = "menuMusicRecent"

        const val FADE_MS = 600L
    }
}
