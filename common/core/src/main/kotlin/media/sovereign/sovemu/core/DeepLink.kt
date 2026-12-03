package media.sovereign.sovemu.core

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder

// Deep links: `sovemu://<server>/<the web client's path>?<its query>`. A self-hosted server
// cannot have verified https App Links (the manifest would have to name its host), so the app
// takes its own scheme, and a link is the web client's URL with `sovemu` for its scheme: the
// server's host, port and any path it is served under, then one of the screens below with the
// web client's own query. The server is matched against the ones accounts are stored for.

/** Where a deep link goes, once it is on a server the app has an account for. */
sealed interface LinkTarget {
    /** `/`: Home. */
    data object Home : LinkTarget

    /** `/?game=N` or `/?details=N`: the game's panel, ready to play. */
    data class Game(val gameId: Int) : LinkTarget

    /** `/system/?id=S`, with `&game=N` the game's panel open on the system's page. */
    data class System(val system: String, val gameId: Int? = null) : LinkTarget

    /** `/search/?q=…`: Search, with the text typed. */
    data class Search(val query: String) : LinkTarget

    /** `/play/?game=N&start=continue|new|<slot>`: the game, started at once. */
    data class Play(val gameId: Int, val start: LinkStart) : LinkTarget
}

/** How a [LinkTarget.Play] starts, as the web client's `start=` says it. */
sealed interface LinkStart {
    /** `continue`: from the automatic save (afresh when the game has none). */
    data object Continue : LinkStart

    /** `new`: afresh. */
    data object New : LinkStart

    /** A number: from that save slot. */
    data class Slot(val slot: Int) : LinkStart

    /** No `start=`: the player asks, as it does when there is a choice. */
    data object Ask : LinkStart
}

/**
 * A parsed deep link: [server] is its server as [StoredAccount.serverKey] gives one (host, port
 * and any path it is served under, without the scheme), [target] where it goes there.
 */
data class DeepLink(val server: String, val target: LinkTarget) {
    companion object {
        const val SCHEME = "sovemu"

        /** The web client's screens a link may name, by the path after the server's own. */
        private val SCREENS = listOf("/system", "/search", "/play")

        /** [uri] as a deep link, or null when it is not one the app can open. */
        fun parse(uri: String): DeepLink? {
            val parsed = try {
                URI(uri.trim())
            } catch (_: URISyntaxException) {
                return null
            }
            if (!parsed.scheme.equals(SCHEME, ignoreCase = true)) return null
            val host = parsed.host?.takeIf { it.isNotBlank() } ?: return null
            val authority = if (parsed.port >= 0) "$host:${parsed.port}" else host
            val path = (parsed.rawPath ?: "").trimEnd('/')
            val screen = SCREENS.firstOrNull { path.endsWith(it) }
            val prefix = if (screen == null) path else path.removeSuffix(screen)
            val query = queryOf(parsed.rawQuery)
            val target = target(screen, query) ?: return null
            return DeepLink(StoredAccount.serverKey(authority + prefix), target)
        }

        private fun target(screen: String?, query: Map<String, String>): LinkTarget? {
            fun id(name: String) = query[name]?.toIntOrNull()?.takeIf { it > 0 }
            return when (screen) {
                null -> (id("game") ?: id("details"))?.let(LinkTarget::Game) ?: LinkTarget.Home

                "/system" -> query["id"]?.takeIf { it.isNotBlank() }
                    ?.let { LinkTarget.System(it, id("game")) }

                "/search" -> LinkTarget.Search(query["q"].orEmpty())

                "/play" -> id("game")?.let { LinkTarget.Play(it, start(query["start"])) }

                else -> null
            }
        }

        private fun start(value: String?): LinkStart = when (value?.lowercase()) {
            null, "" -> LinkStart.Ask
            "continue" -> LinkStart.Continue
            "new" -> LinkStart.New
            else -> value.toIntOrNull()?.takeIf { it >= 0 }?.let(LinkStart::Slot) ?: LinkStart.Ask
        }

        /** The query's parameters, decoded; the first of a name repeated wins. */
        private fun queryOf(raw: String?): Map<String, String> {
            if (raw.isNullOrEmpty()) return emptyMap()
            val out = LinkedHashMap<String, String>()
            for (pair in raw.split('&')) {
                if (pair.isEmpty()) continue
                val eq = pair.indexOf('=')
                val name = decode(if (eq >= 0) pair.substring(0, eq) else pair) ?: continue
                val value = decode(if (eq >= 0) pair.substring(eq + 1) else "") ?: continue
                out.putIfAbsent(name, value)
            }
            return out
        }

        private fun decode(s: String): String? = try {
            URLDecoder.decode(s, Charsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            null
        }

        /**
         * Whether a server address and a link's [DeepLink.server] are the same server: as
         * [StoredAccount.sameServer], and a link without a port matches an address that names
         * the default one (`:80`, `:443`), and the other way round.
         */
        fun sameServer(address: String, linkServer: String): Boolean =
            withoutDefaultPort(StoredAccount.serverKey(address)) ==
                withoutDefaultPort(StoredAccount.serverKey(linkServer))

        private fun withoutDefaultPort(key: String): String {
            val slash = key.indexOf('/').let { if (it < 0) key.length else it }
            val authority = key.substring(0, slash)
            val bare = authority.removeSuffix(":80").removeSuffix(":443")
            return bare + key.substring(slash)
        }
    }
}

/** What the app does with a link, by the server it is on. */
sealed interface LinkLanding {
    /** On the server in use: open it there (once someone is signed in). */
    data object Here : LinkLanding

    /** On another server with accounts on this device: move to it, then open it. */
    data class Move(val server: KnownServer) : LinkLanding

    /** On a server nobody here is signed in to: it cannot be opened. */
    data object Unknown : LinkLanding

    companion object {
        /** Where [link] lands, given the stored [accounts] and the server in use, [current]. */
        fun of(link: DeepLink, accounts: List<StoredAccount>, current: String?): LinkLanding {
            val servers = KnownServers.list(accounts, current)
            val match = servers.firstOrNull { DeepLink.sameServer(it.address, link.server) }
            return when {
                match == null -> Unknown
                match.inUse -> Here
                else -> Move(match)
            }
        }
    }
}

/** What opening a link needs of the server: a game by its ID. */
fun interface LinkService {
    suspend fun game(id: Int): Game
}

/** The screens a link opens, over Home, in order. */
sealed interface LinkStep {
    /** Search, [query] typed. */
    data class Search(val query: String) : LinkStep

    /** A system's games, [gameId]'s panel open on it. */
    data class System(val system: String, val gameId: Int?) : LinkStep

    /** [game], started as [start] says. */
    data class Play(val game: Game, val start: LinkStart) : LinkStep
}

/** Turns a [LinkTarget] into the [LinkStep]s that show it. */
object LinkPlan {
    /**
     * The steps for [target]: a game's panel is on its system's page, and a game started from a
     * link is over its panel, so Back from it lands there. A game the server cannot find throws.
     */
    suspend fun of(target: LinkTarget, service: LinkService): List<LinkStep> = when (target) {
        LinkTarget.Home -> emptyList()

        is LinkTarget.Search -> listOf(LinkStep.Search(target.query))

        is LinkTarget.System -> listOf(LinkStep.System(target.system, target.gameId))

        is LinkTarget.Game -> {
            val game = service.game(target.gameId)
            listOf(LinkStep.System(game.system, game.id))
        }

        is LinkTarget.Play -> {
            val game = service.game(target.gameId)
            // Continue with nothing to continue from starts afresh rather than failing.
            val start = if (target.start == LinkStart.Continue && game.autoSave == null) {
                LinkStart.New
            } else {
                target.start
            }
            listOf(LinkStep.System(game.system, game.id), LinkStep.Play(game, start))
        }
    }
}
