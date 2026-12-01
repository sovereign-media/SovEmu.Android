package media.sovereign.sovemu.ui

import androidx.compose.ui.unit.dp

/**
 * The heights of Home's game cards (its rows and Search's). A card's width follows its art's
 * shape (`cardAspect`), so a row's cards line up by height: the portrait card's is that of the
 * old 160 dp 3:4 card, the wide (Continue) card's that of the old 288 dp 16:9 one.
 */
object GameCardDefaults {
    val PortraitHeight = (640f / 3f).dp
    val WideHeight = 162.dp
}
