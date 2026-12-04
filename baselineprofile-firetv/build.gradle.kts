// The Fire TV app's baseline-profile generator: the Android TV generator's walk
// (:baselineprofile's source, compiled here again), driving the Fire TV app, so the profile names
// the Fire TV app's own classes (its activity, its application, its Hilt components) where a
// borrowed Android TV profile named the other app's. Nothing depends on it and CI does not run it.
//
// `./gradlew :apps:firetv:generateBaselineProfile`, with an Android TV emulator of API 33 or later
// attached (the Fire TV app installs there; set ANDROID_SERIAL when other devices are) and its
// release-shaped build signed in to a server with games, writes
// `apps/firetv/src/release/generated/baselineProfiles/`. Commit those files.
plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "media.sovereign.sovemu.baselineprofile.firetv"
    compileSdk = 37

    defaultConfig {
        // Macrobenchmark cannot read ART profiles below 28; the app's floor is 28 anyway.
        minSdk = 28
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testInstrumentationRunnerArguments["targetPackage"] = "media.sovereign.sovemu.firetv"
    }

    sourceSets.getByName("main").kotlin.directories.add("../baselineprofile/src/main/kotlin")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    targetProjectPath = ":apps:firetv"
}

baselineProfile {
    // Whatever device is attached, rather than a managed one.
    useConnectedDevices = true
}

dependencies {
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.androidx.uiautomator)
    implementation(libs.androidx.junit)
    implementation(libs.androidx.test.runner)
}
