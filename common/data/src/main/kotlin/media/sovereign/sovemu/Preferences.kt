package media.sovereign.sovemu

import media.sovereign.sovemu.core.GameSort
import media.sovereign.sovemu.core.MusicVolume

// The app's own choices, kept in [Settings] beside the sign-in: set from the Account screen and
// the game list, read by the screens and the player.

/**
 * Background music in the menus: on by default on a TV ([tv]), off on a phone or tablet, where it
 * is turned on from the Account screen. A choice made either way is kept.
 */
fun Settings.music(tv: Boolean): Boolean = prefs.getBoolean("music", tv)

fun Settings.setMusic(on: Boolean) = prefs.edit().putBoolean("music", on).apply()

/** The menu music's volume, 0 to 1 ([MusicVolume.DEFAULT] until chosen). */
var Settings.musicVolume: Float
    get() = MusicVolume.clamp(prefs.getFloat("music_volume", MusicVolume.DEFAULT))
    set(value) = prefs.edit().putFloat("music_volume", MusicVolume.clamp(value)).apply()

/** The stats overlay over a game (off by default). */
var Settings.stats: Boolean
    get() = prefs.getBoolean("stats", false)
    set(value) = prefs.edit().putBoolean("stats", value).apply()

/** The game list's sort, kept across launches like the web client's. */
var Settings.sort: GameSort
    get() = runCatching { GameSort.valueOf(prefs.getString("sort", null)!!) }
        .getOrDefault(GameSort.TITLE)
    set(value) = prefs.edit().putString("sort", value.name).apply()

/** The system the Account screen's controller settings last showed; null before the first. */
var Settings.controllersSystem: String?
    get() = prefs.getString("controllers_system", null)
    set(value) = prefs.edit().putString("controllers_system", value).apply()
