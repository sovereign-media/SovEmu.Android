package media.sovereign.sovemu.buildlogic

import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.FilterConfiguration
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.getByType

/** One of the apps under `apps/`: a thin shell over `:common:feature`. */
class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("com.android.application")
            val android = extensions.getByType<ApplicationExtension>()
            val app = extensions.create<SovEmuAppExtension>("sovemuApp")
            app.releaseAbis.convention(SovEmuAppExtension.ALL_ABIS)
            configureSovEmuAndroid(android)
            android.defaultConfig.targetSdk = SovEmuSdk.TARGET

            // A release's version comes from its tag (`-Psovemu.version=1.2.3-rc.1`, set by
            // release.yml), which also splits the release into one APK per ABI. Any other build
            // is 0.0.0-dev.
            val tagged = property("sovemu.version", "SOVEMU_VERSION")
            val version = tagged?.let(ReleaseVersion::parse) ?: ReleaseVersion.DEV
            android.defaultConfig.versionName = version.name
            android.defaultConfig.versionCode = version.code + ReleaseVersion.abiDigit(null)

            // The commit, for the Account screen's App version (BuildProvenance).
            android.buildFeatures.buildConfig = true
            android.defaultConfig.buildConfigField(
                "String",
                "GIT_SHA",
                "\"${BuildProvenance.gitSha(this)}\"",
            )

            // The debug build is an app of its own (`….debug`, "SovEmu Debug"), so it installs
            // beside a release rather than over it, and never replaces what the household uses.
            android.buildFeatures.resValues = true
            android.buildTypes.getByName("debug") {
                applicationIdSuffix = ".debug"
                resValue("string", "app_name", "SovEmu Debug")
            }

            // Native code (WebRTC's, ~12 MB an ABI) only for 64-bit ARM and the x86_64
            // emulator, so a debug build merges and packages two ABIs rather than four.
            // `-Pabi=armeabi-v7a` (a 32-bit device such as a Fire TV Stick; a comma-separated
            // list for several) or `-Pabi=all` builds others. Android Studio's Run already
            // packages only the ABI of the device it installs on. Not with the release's ABI
            // splits, which AGP refuses beside abiFilters.
            val abi = providers.gradleProperty("abi").getOrElse("arm64-v8a,x86_64")
            if (tagged == null) {
                android.buildTypes.getByName("debug") {
                    if (abi != "all") ndk.abiFilters += abi.split(',').map(String::trim)
                }
            }

            val releaseKey = releaseSigning(android)
            if (tagged != null && !releaseKey) {
                throw GradleException(
                    "sovemu.version $tagged is a release, and a release is signed with the " +
                        "release key: set sovemu.keystore (or SOVEMU_KEYSTORE) and its passwords",
                )
            }
            android.buildTypes.getByName("release") {
                // Compose is much faster shrunk and optimised by R8 than in a debug build:
                // install this one to use the app (assembleRelease), the debug build to debug
                // it. The keep rules travel with the libraries that need them.
                isMinifyEnabled = true
                isShrinkResources = true
                proguardFiles(android.getDefaultProguardFile("proguard-android-optimize.txt"))
                // The release key when this machine has it (CI's tag builds always do), so the
                // APK installs over a published release; else the debug key, so a release built
                // by hand still sideloads.
                signingConfig = android.signingConfigs.getByName(
                    if (releaseKey) "release" else "debug",
                )
            }

            val components = extensions.getByType<ApplicationAndroidComponentsExtension>()
            // After the app's own build file, which may narrow its ABIs (sovemuApp).
            components.finalizeDsl { dsl ->
                if (tagged != null) {
                    dsl.splits.abi {
                        isEnable = true
                        reset()
                        include(*app.releaseAbis.get().toTypedArray())
                        isUniversalApk = true
                    }
                }
            }
            components.onVariants(components.selector().withBuildType("release")) { variant ->
                // The universal APK holds only the app's ABIs too.
                val left = SovEmuAppExtension.ALL_ABIS - app.releaseAbis.get().toSet()
                variant.packaging.jniLibs.excludes.addAll(left.map { "lib/$it/**" })
                variant.outputs.forEach { output ->
                    val abi = output.filters
                        .firstOrNull { it.filterType == FilterConfiguration.FilterType.ABI }
                        ?.identifier
                    output.versionCode.set(version.code + ReleaseVersion.abiDigit(abi))
                }
            }
        }
    }

    /**
     * The release key's signing config, when this machine has the key: `sovemu.keystore` (a
     * PKCS12 file), `sovemu.keystore.password`, `sovemu.key.alias` and `sovemu.key.password`,
     * as Gradle properties (`~/.gradle/gradle.properties`) or the environment
     * (`SOVEMU_KEYSTORE`, `SOVEMU_KEYSTORE_PASSWORD`, `SOVEMU_KEY_ALIAS`,
     * `SOVEMU_KEY_PASSWORD`, which release.yml sets from the repository's secrets). Never in
     * the repository.
     */
    private fun Project.releaseSigning(android: ApplicationExtension): Boolean {
        val store = property("sovemu.keystore", "SOVEMU_KEYSTORE") ?: return false
        val file = file(store)
        if (!file.isFile) throw GradleException("sovemu.keystore $store is not a file")
        android.signingConfigs.create("release") {
            storeFile = file
            storeType = "pkcs12"
            storePassword = required("sovemu.keystore.password", "SOVEMU_KEYSTORE_PASSWORD")
            keyAlias = required("sovemu.key.alias", "SOVEMU_KEY_ALIAS")
            keyPassword = required("sovemu.key.password", "SOVEMU_KEY_PASSWORD")
        }
        return true
    }

    private fun Project.property(name: String, env: String): String? = providers
        .gradleProperty(name)
        .orElse(providers.environmentVariable(env))
        .orNull
        ?.takeIf { it.isNotBlank() }

    private fun Project.required(name: String, env: String): String = property(name, env)
        ?: throw GradleException("sovemu.keystore is set, but $name (or $env) is not")
}
