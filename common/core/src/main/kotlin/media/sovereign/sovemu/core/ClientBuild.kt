package media.sovereign.sovemu.core

/**
 * Which build of the app this is: the version and the commit each app stamps in its
 * `BuildConfig` (`versionName`, `GIT_SHA`), read back by its `ClientInfoModule`. Pure, so the
 * deciding is tested here; the apps only pass their `BuildConfig` through.
 */
object ClientBuild {
    private const val SHORT_SHA_LENGTH = 7

    /**
     * The commit cut to the 7 characters git shows, as the server's beside it. A `-dirty` suffix
     * stays: it says the commit alone cannot reproduce this build. Empty stays empty.
     */
    fun shortSha(sha: String): String {
        val text = sha.trim()
        val cut = text.indexOf('-')
        if (cut < 0) return text.take(SHORT_SHA_LENGTH)
        return text.substring(0, cut).take(SHORT_SHA_LENGTH) + text.substring(cut)
    }

    /**
     * A version with its commit in brackets, `0.1.0 (abc1234)`, the commit cut to 7 characters;
     * the version alone when no commit is known.
     */
    fun withCommit(version: String, commit: String?): String {
        val sha = shortSha(commit.orEmpty())
        return if (sha.isEmpty()) version else "$version ($sha)"
    }
}
