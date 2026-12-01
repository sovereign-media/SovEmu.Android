package media.sovereign.sovemu.buildlogic

import org.gradle.api.Project

/**
 * The commit an app is built from, stamped into its `BuildConfig.GIT_SHA` so the Account
 * screen's *App version* says which build is on the device (`0.1.0 (abc1234)`); `ClientBuild`
 * (`:common:core`) shortens it.
 *
 * CI's `GITHUB_SHA` first; else the checkout's own commit, with `-dirty` when tracked files have
 * uncommitted changes (an untracked file is not part of the build); else empty, and the version
 * is shown alone. Worked out once for the three apps: under the configuration cache, every `git`
 * run is run again before each build to check the cached configuration still holds.
 */
internal object BuildProvenance {
    private const val SHARED_KEY = "media.sovereign.sovemu.buildlogic.gitSha"

    fun gitSha(project: Project): String {
        val shared = project.rootProject.extensions.extraProperties
        if (shared.has(SHARED_KEY)) return shared.get(SHARED_KEY) as String
        return resolve(project).also { shared.set(SHARED_KEY, it) }
    }

    private fun resolve(project: Project): String {
        project.providers.environmentVariable("GITHUB_SHA").orNull?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { return it }
        // `--exclude=*` leaves no tag to describe from, so `--always` prints the full commit,
        // with `-dirty` after it when the tree has tracked changes.
        return try {
            val exec = project.providers.exec {
                commandLine(
                    "git",
                    "describe",
                    "--always",
                    "--dirty",
                    "--abbrev=40",
                    "--exclude=*",
                )
                workingDir = project.rootDir
                isIgnoreExitValue = true
            }
            if (exec.result.get().exitValue == 0) {
                exec.standardOutput.asText.get().trim()
            } else {
                ""
            }
        } catch (_: Exception) {
            // No git on the PATH, or not a checkout: the version is shown without a commit.
            ""
        }
    }
}
