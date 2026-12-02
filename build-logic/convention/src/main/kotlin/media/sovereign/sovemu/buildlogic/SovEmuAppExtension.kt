package media.sovereign.sovemu.buildlogic

import org.gradle.api.provider.ListProperty

/** What an app under `apps/` says about its own release (`sovemuApp { … }`). */
abstract class SovEmuAppExtension {
    /**
     * The ABIs its release ships: one APK each, and the universal APK holds only these.
     * Every ABI the native code builds for by default ([ALL_ABIS]); the Fire TV app, whose
     * devices are all ARM, names only the two ARM ones.
     */
    abstract val releaseAbis: ListProperty<String>

    companion object {
        val ALL_ABIS = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
    }
}
