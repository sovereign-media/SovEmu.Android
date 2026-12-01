package media.sovereign.sovemu.core

/**
 * Which app this is, as each app's own Hilt module says (`ClientInfoModule`), as
 * Sovereign.Android's: the only thing that knows which surface a build is. [tv] is the Android
 * TV and Fire TV apps (the D-pad, the TV keyboard, no touch controller); false, the phone and
 * tablet app.
 */
data class ClientInfo(val kind: ClientKind) {
    val tv: Boolean get() = kind == ClientKind.TV
}

/**
 * What a player calls the client they play on, as the app's text names it ("This TV is falling
 * behind"), never "device": the one place that choice is made. The TV apps are a [TV] (Android
 * TV, Google TV and Fire TV); the phone and tablet app is a [Tablet] or a [Phone] by the
 * screen's smallest width ([handheld]), as Android's `sw600dp` resources tell them apart.
 */
enum class ClientKind(val noun: String) {
    TV("TV"),
    Tablet("tablet"),
    Phone("phone"),
    ;

    companion object {
        /** The smallest width, in dp, from which a handheld is a tablet. */
        const val TABLET_MIN_WIDTH_DP = 600

        /** A phone or a tablet, by the screen's smallest width (`smallestScreenWidthDp`). */
        fun handheld(smallestWidthDp: Int): ClientKind =
            if (smallestWidthDp >= TABLET_MIN_WIDTH_DP) Tablet else Phone
    }
}
