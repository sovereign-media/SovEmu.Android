package media.sovereign.sovemu.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import media.sovereign.sovemu.designsystem.R

// The app's typeface: Roboto, bundled (res/font/roboto.ttf, Google's variable Roboto under the
// SIL Open Font License 1.1, assets/licenses/roboto-OFL.txt) rather than whatever sans the device
// has: Fire OS sets its own (Amazon Ember), and a TV maker may too, so the same screen read
// differently from one device to the next. A character Roboto lacks (Chinese, Japanese, emoji)
// falls back to the device's own fonts, as Android does for any font.

/** Roboto, at the weights the app uses: each read from the variable font at its exact weight. */
val Roboto: FontFamily = FontFamily(
    listOf(
        FontWeight.Normal,
        FontWeight.Medium,
        FontWeight.SemiBold,
        FontWeight.Bold,
        FontWeight.Black,
    ).map { weight ->
        Font(
            R.font.roboto,
            weight = weight,
            variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
        )
    },
)

/** Material's type scale in [Roboto], so its components and plain `Text` use it too. */
internal val RobotoTypography: Typography = Typography().let { t ->
    t.copy(
        displayLarge = t.displayLarge.copy(fontFamily = Roboto),
        displayMedium = t.displayMedium.copy(fontFamily = Roboto),
        displaySmall = t.displaySmall.copy(fontFamily = Roboto),
        headlineLarge = t.headlineLarge.copy(fontFamily = Roboto),
        headlineMedium = t.headlineMedium.copy(fontFamily = Roboto),
        headlineSmall = t.headlineSmall.copy(fontFamily = Roboto),
        titleLarge = t.titleLarge.copy(fontFamily = Roboto),
        titleMedium = t.titleMedium.copy(fontFamily = Roboto),
        titleSmall = t.titleSmall.copy(fontFamily = Roboto),
        bodyLarge = t.bodyLarge.copy(fontFamily = Roboto),
        bodyMedium = t.bodyMedium.copy(fontFamily = Roboto),
        bodySmall = t.bodySmall.copy(fontFamily = Roboto),
        labelLarge = t.labelLarge.copy(fontFamily = Roboto),
        labelMedium = t.labelMedium.copy(fontFamily = Roboto),
        labelSmall = t.labelSmall.copy(fontFamily = Roboto),
    )
}
