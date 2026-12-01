package media.sovereign.sovemu.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import media.sovereign.sovemu.core.graphql.AccountQuery
import media.sovereign.sovemu.core.graphql.type.Role

/**
 * What the Account screen's Profile tab says about the signed-in user and the server, as the
 * `Account` query answers: [joinedAt] and [lastPlayedAt] are the server's UTC
 * `YYYY-MM-DD HH:MM:SS`, [serverStartedAt] Unix seconds.
 */
data class AccountFacts(
    val username: String,
    val admin: Boolean,
    val joinedAt: String?,
    val gamesPlayed: Int,
    val lastPlayedAt: String?,
    val saveBytes: Double,
    val saveFiles: Int,
    val serverVersion: String,
    val serverRevision: String?,
    val serverStartedAt: Double,
)

fun AccountQuery.Data.toFacts(): AccountFacts = AccountFacts(
    username = me.user.username,
    admin = me.user.role == Role.ADMIN,
    joinedAt = me.joinedAt,
    gamesPlayed = me.gamesPlayed,
    lastPlayedAt = me.lastPlayedAt,
    saveBytes = me.saveBytes,
    saveFiles = me.saveFiles,
    serverVersion = buildInfo.version,
    serverRevision = buildInfo.revision,
    serverStartedAt = buildInfo.startedAt,
)

/** The Account screen's words, and how it writes its facts. Pure, so tested on the JVM. */
object AccountText {
    const val TITLE = "Account"
    const val PROFILE = "Profile"
    const val SETTINGS = "Settings"

    /** A fact still loading. */
    const val LOADING = "…"

    /** A fact whose query failed. */
    const val UNAVAILABLE = "Unavailable"

    /** A fact with nothing to say. */
    const val EMPTY = "—"
    const val NEVER = "Never"
    const val NONE = "None"

    const val SIGN_OUT = "Sign out"

    const val MUSIC = "Music"
    const val MUSIC_HINT = "Plays menu music while you browse."
    const val SCREENSAVER = "Screensaver"
    const val SCREENSAVER_HINT = "Dims the screen when nothing is pressed."
    const val CONTROLLERS = "Controllers"
    const val CONTROLLERS_HINT = "Map buttons for each system."
    const val DISPLAY_FILTERS = "Display filters"
    const val DISPLAY_FILTERS_HINT = "Scanlines and screen shaders for each system."

    private val DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    private val SERVER_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    /** The role pill: "Admin" or "Viewer". */
    fun role(admin: Boolean): String = if (admin) "Admin" else "Viewer"

    /**
     * The server's UTC `YYYY-MM-DD HH:MM:SS` as a date in [zone]: "1 Dec 2026". Null for none, or
     * for a time it cannot read.
     */
    fun date(utc: String?, zone: ZoneId): String? {
        if (utc.isNullOrBlank()) return null
        return try {
            LocalDateTime.parse(utc.trim(), SERVER_TIME)
                .atOffset(ZoneOffset.UTC)
                .atZoneSameInstant(zone)
                .format(DATE)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    /** "12 files · 3.4 MB", "1 file · 820 KB"; "None" with no files. */
    fun saves(files: Int, bytes: Double): String = when (files) {
        0 -> NONE
        1 -> "1 file · ${formatSize(bytes)}"
        else -> "$files files · ${formatSize(bytes)}"
    }

    /** How long the server has run, from [startedAt] (Unix seconds) to [now]. */
    fun uptime(startedAt: Double, now: Instant): String =
        uptime(Duration.ofSeconds((now.epochSecond - startedAt.toLong()).coerceAtLeast(0)))

    /** "3 days, 4 hours", "5 hours, 12 minutes", "2 minutes", "less than a minute". */
    fun uptime(running: Duration): String {
        val days = running.toDays()
        val hours = running.toHours() % 24
        val minutes = running.toMinutes() % 60
        return when {
            days > 0 -> listOfNotNull(
                count(days, "day"),
                hours.takeIf { it > 0 }?.let { count(it, "hour") },
            ).joinToString(", ")

            hours > 0 -> listOfNotNull(
                count(hours, "hour"),
                minutes.takeIf { it > 0 }?.let { count(it, "minute") },
            ).joinToString(", ")

            minutes > 0 -> count(minutes, "minute")

            else -> "less than a minute"
        }
    }

    /** The screensaver's value: "After 3 minutes", "After 1 minute", or "Off" for 0. */
    fun screensaver(minutes: Int): String = when (minutes) {
        0 -> "Off"
        else -> "After ${count(minutes.toLong(), "minute")}"
    }

    private fun count(n: Long, unit: String) = if (n == 1L) "1 $unit" else "$n ${unit}s"
}

/** The Profile tab, every fact written out: what both surfaces draw. */
data class ProfileFacts(
    /** Who is signed in; null until known. */
    val username: String?,
    /** "Admin" or "Viewer"; null until known. */
    val role: String?,
    val memberSince: String,
    val gamesPlayed: String,
    val lastPlayed: String,
    val saves: String,
    val device: String,
    val appVersion: String,
    val server: String,
    val serverVersion: String,
) {
    companion object {
        /**
         * The facts from the `Account` query's answer: [facts] once it has come, [failed] if it
         * could not. Until then the names come from the signed-in [user] ([admin] its role) and
         * every other account fact reads "…"; a failed query reads "Unavailable". [device],
         * [appVersion] and [server] are this app's own and never wait.
         */
        fun of(
            facts: AccountFacts?,
            failed: Boolean,
            user: String?,
            admin: Boolean?,
            device: String,
            appVersion: String,
            server: String,
            zone: ZoneId,
        ): ProfileFacts {
            val pending = if (failed) AccountText.UNAVAILABLE else AccountText.LOADING
            return ProfileFacts(
                username = facts?.username ?: user,
                role = (facts?.admin ?: admin)?.let(AccountText::role),
                memberSince =
                    facts?.let { AccountText.date(it.joinedAt, zone) ?: AccountText.EMPTY }
                        ?: pending,
                gamesPlayed = facts?.gamesPlayed?.toString() ?: pending,
                lastPlayed =
                    facts?.let { AccountText.date(it.lastPlayedAt, zone) ?: AccountText.NEVER }
                        ?: pending,
                saves = facts?.let { AccountText.saves(it.saveFiles, it.saveBytes) } ?: pending,
                device = device.ifBlank { AccountText.EMPTY },
                appVersion = appVersion.ifBlank { AccountText.EMPTY },
                server = server.ifBlank { AccountText.EMPTY },
                serverVersion = facts?.let {
                    ClientBuild.withCommit(it.serverVersion, it.serverRevision)
                } ?: pending,
            )
        }

        /** The server's uptime at [now], or "…" / "Unavailable" while it is not known. */
        fun uptime(facts: AccountFacts?, failed: Boolean, now: Instant): String = when {
            facts != null -> AccountText.uptime(facts.serverStartedAt, now)
            failed -> AccountText.UNAVAILABLE
            else -> AccountText.LOADING
        }
    }
}
