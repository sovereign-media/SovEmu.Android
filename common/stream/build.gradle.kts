// A game's stream: the WebRTC session (`Stream`), its video view (`StreamView`), the decoder
// factory that asks for low latency, and the controllers and their input (`Controller`,
// `InputPresence`). The only module that pulls in WebRTC.
plugins {
    id("sovemu.android.library")
}

android {
    namespace = "media.sovereign.sovemu.stream"
    defaultConfig {
        // WebRTC is called from native code (JNI) by name: kept in every app that shrinks.
        consumerProguardFiles("consumer-rules.pro")
    }
    // libvpx's VP9 decoder, for VP9 in 4:4:4 (FullColourVp9Decoder): a pinned release, built
    // by src/main/cpp/CMakeLists.txt for each ABI the app packages.
    ndkVersion = "29.0.14206865"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }
}

// The display filters' reference shader is SovEmu's docs/display-filters.glsl, copied as it is
// (this repository builds on its own); `./gradlew :common:stream:syncShader` refreshes it from
// the SovEmu checkout this is a submodule of, and FilterDrawerTest checks the two match there.
tasks.register<Copy>("syncShader") {
    description = "Copies docs/display-filters.glsl from the enclosing SovEmu checkout."
    from(rootProject.file("../docs/display-filters.glsl"))
    into("src/main/assets")
}

dependencies {
    api(project(":common:data"))
    // A pinned binary dependency: move it deliberately, with an emulator check of a session.
    api(libs.webrtc)
    implementation(libs.androidx.core.ktx)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}
