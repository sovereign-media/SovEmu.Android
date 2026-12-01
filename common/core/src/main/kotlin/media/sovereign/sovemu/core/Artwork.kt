package media.sovereign.sovemu.core

import kotlin.math.abs
import kotlin.math.ln

/** How far (as a ratio) art's shape may be from its card's and still fill it, as the web's. */
private const val CLOSE = 1.15

/** A card's shape when its system gives none: the old portrait card. */
const val DEFAULT_BOX_ASPECT = 3f / 4f

/**
 * Whether box art fills its card (cropping a little) rather than showing whole inside it. A
 * system's cards take the shape of its boxes (`System.boxAspect`: SNES landscape, NES portrait);
 * art close to that shape fills the card, art of another shape (a Super Famicom box in a SNES
 * grid, a screenshot) is shown whole. Unknown shapes fill. The same rule as SovEmu.Web's
 * `artFit` (`src/lib/boxArt.ts`).
 */
fun artFills(imageAspect: Float, cardAspect: Float): Boolean {
    if (!(imageAspect > 0f) || !(cardAspect > 0f)) return true
    return abs(ln(imageAspect / cardAspect)) <= ln(CLOSE)
}

/** The shape a save's screenshot is shown at when the server gives none: a console's 4:3. */
const val DEFAULT_SHOT_ASPECT = 4f / 3f

/**
 * The shape to show a save's screenshot at (`SaveSlot.screenshotAspect`), else 4:3. The picture
 * is the core's frame as it drew it (256×224 for a SNES), so it is stretched to this shape.
 */
fun shotAspect(aspect: Double?): Float =
    aspect?.toFloat()?.takeIf { it > 0f && it.isFinite() } ?: DEFAULT_SHOT_ASPECT

/** What a Home card shows: where the player left off (their save's screenshot), or art. */
enum class CardArtKind { Screenshot, Art }

/**
 * A Home card's picture: its path, what it is, and its shape (width over height; null when the
 * server has not measured it).
 */
data class CardArt(val path: String, val kind: CardArtKind, val aspect: Float?)

/**
 * A Home card's picture, at a card's size. A wide (landscape) card shows where the player left
 * off (the auto save's screenshot, at the shape the player shows it), else the screenshot-style
 * image, else the box art; a portrait card shows the box art, else the image. As SovEmu.Web's
 * `cardArt` (`src/lib/home.ts`).
 */
fun cardArt(game: Game, wide: Boolean): CardArt? {
    val save = if (wide) game.autoSave else null
    save?.screenshotUrl?.let {
        return CardArt(it, CardArtKind.Screenshot, save.screenshotAspect?.toFloat())
    }
    val image = game.imageSmall?.let { CardArt(it, CardArtKind.Art, game.imageAspect?.toFloat()) }
    val box = game.thumb?.let { CardArt(it, CardArtKind.Art, game.thumbAspect?.toFloat()) }
    return if (wide) image ?: box else box ?: image
}

/**
 * The shapes a kind of Home card may take (width over height), and its shape for art whose shape
 * is not known. Art beyond them is trimmed to fit.
 */
data class CardShape(val min: Float, val max: Float, val fallback: Float)

/** The shapes of Home's cards, as SovEmu.Web's `CARD_SHAPES`. */
object CardShapes {
    /** A box-art card: from a tall clamshell to a wide SNES box; the old 3:4 card otherwise. */
    val Portrait = CardShape(min = 0.65f, max = 1.5f, fallback = 3f / 4f)

    /** A Continue card: from square to 16:9. */
    val Wide = CardShape(min = 1f, max = 16f / 9f, fallback = 16f / 9f)
}

/** The shape of a Home card for its art: the art's own, within the card's range. */
fun cardAspect(aspect: Float?, wide: Boolean): Float {
    val s = if (wide) CardShapes.Wide else CardShapes.Portrait
    return if (aspect != null && aspect > 0f && aspect.isFinite()) {
        aspect.coerceIn(s.min, s.max)
    } else {
        s.fallback
    }
}

/** A picture's size within a box, each as a fraction of the box's. */
data class PictureFit(val width: Float, val height: Float)

/**
 * Where a picture of shape [picture] sits, whole, in a box of shape [box] (each width over
 * height): its width and height as fractions of the box's. As SovEmu.Web's `fitWithin`.
 */
fun fitWithin(picture: Float, box: Float): PictureFit {
    if (!(picture > 0f) || !(box > 0f)) return PictureFit(1f, 1f)
    return if (picture >= box) PictureFit(1f, box / picture) else PictureFit(picture / box, 1f)
}
