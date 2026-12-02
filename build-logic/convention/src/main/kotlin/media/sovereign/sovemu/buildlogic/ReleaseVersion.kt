package media.sovereign.sovemu.buildlogic

import org.gradle.api.GradleException

/**
 * The version a build is stamped with. A release build gets it from its tag
 * (`-Psovemu.version=1.2.3-rc.1`, `.github/workflows/release.yml`): the tag is the only place a
 * release's version is set. Any other build is [DEV].
 *
 * [code] is the `versionCode` before its ABI digit: it ascends from rc to rc to release, so every
 * release installs over the one before, and a release over its own rcs:
 * `((major·10000 + minor·100 + patch)·1000 + (rc ? N : 999))·10 + abi`. `0.1.0-rc.1` is
 * `1000010 + abi`, `0.1.0` `1009990 + abi`. Android's ceiling (2 100 000 000) leaves majors up
 * to 20.
 */
internal data class ReleaseVersion(val name: String, val code: Int) {
    companion object {
        /** A build that is not a release: debug builds, and a release build run by hand. */
        val DEV = ReleaseVersion("0.0.0-dev", 1)

        private val SHAPE = Regex("""^(\d+)\.(\d+)\.(\d+)(?:-rc\.(\d+))?$""")
        private const val MAX_MAJOR = 20
        private const val MAX_PART = 99
        private const val MAX_RC = 998
        private const val RELEASE_SLOT = 999

        fun parse(version: String): ReleaseVersion {
            val m = SHAPE.matchEntire(version.trim().removePrefix("v"))
                ?: throw GradleException(
                    "sovemu.version '$version' is neither X.Y.Z nor X.Y.Z-rc.N",
                )
            val (major, minor, patch) = m.groupValues.drop(1).take(3).map(String::toInt)
            val rc = m.groupValues[4].takeIf { it.isNotEmpty() }?.toInt()
            if (major > MAX_MAJOR || minor > MAX_PART || patch > MAX_PART) {
                throw GradleException("sovemu.version '$version' is past what versionCode holds")
            }
            if (rc != null && rc !in 1..MAX_RC) {
                throw GradleException("sovemu.version '$version': an rc is numbered 1 to $MAX_RC")
            }
            val base = (major * 10_000 + minor * 100 + patch) * 1000 + (rc ?: RELEASE_SLOT)
            return ReleaseVersion(m.value, base * 10)
        }

        /**
         * The last digit of an APK's `versionCode`: an arm64 device that can take the 32-bit APK
         * too prefers the 64-bit one, and the universal APK outranks every split.
         */
        fun abiDigit(abi: String?): Int = when (abi) {
            "x86" -> 1
            "armeabi-v7a" -> 2
            "x86_64" -> 3
            "arm64-v8a" -> 4
            null -> 5
            else -> throw GradleException("no versionCode digit for ABI $abi")
        }
    }
}
