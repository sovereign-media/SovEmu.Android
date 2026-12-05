package media.sovereign.sovemu.ui

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import media.sovereign.sovemu.core.MusicVolume
import media.sovereign.sovemu.core.SystemSummary

/** Which section a screen belongs to, lit in the navigation. */
enum class Section { Home, Search, Systems, Account }

/** Where the navigation can go. */
class Nav(
    val home: () -> Unit,
    val search: () -> Unit,
    val system: (SystemSummary) -> Unit,
    /** Whether the menus' background music is on, and the switch. */
    val music: () -> Boolean,
    val toggleMusic: () -> Unit,
    val signOut: () -> Unit,
    /** The Account screen: the profile and the settings, from the avatar's entry. */
    val account: () -> Unit = {},
    /** *Sign in a TV*: approve a TV's code with this sign-in (phones and tablets). */
    val signInTv: () -> Unit = {},
    /** *Change user or server*: *Who's watching?*, with *Choose a server* one step on. */
    val accounts: () -> Unit = {},
    /** *Controllers*: every controller's player and buttons, for any system. */
    val controllers: () -> Unit = {},
    /** *Display filters*: each system's filter (docs/DISPLAY_FILTERS.md in SovEmu). */
    val displayFilters: () -> Unit = {},
    /** *Connection test*: how a game's stream reaches this device (SovEmu#395). */
    val connectionTest: () -> Unit = {},
    /** The music's volume, 0 to 1, and its slider. */
    val musicVolume: () -> Float = { MusicVolume.DEFAULT },
    val setMusicVolume: (Float) -> Unit = {},
)

/** Up to two initials for an account's avatar: "Bruce Lee" → "BL", "mum" → "M". */
fun initials(name: String): String {
    val parts = name.trim().split(Regex("[\\s._-]+")).filter { it.isNotEmpty() }
    val letters = if (parts.size > 1) {
        "${parts[0][0]}${parts[1][0]}"
    } else {
        (parts.firstOrNull() ?: "?").take(1)
    }
    return letters.uppercase()
}
