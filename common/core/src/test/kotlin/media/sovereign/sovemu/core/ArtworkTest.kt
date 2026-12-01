package media.sovereign.sovemu.core

import media.sovereign.sovemu.core.graphql.fragment.GameFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkTest {
    @Test
    fun artOfNearlyTheCardsShapeFillsIt() {
        assertTrue(artFills(1.4f, 1.4f))
        assertTrue("a US SNES box in a SNES card", artFills(1.33f, 1.4f))
        assertTrue(artFills(0.7f, 0.72f))
    }

    @Test
    fun artOfAnotherShapeIsShownWhole() {
        assertFalse("a Super Famicom box in a SNES card", artFills(0.72f, 1.4f))
        assertFalse(artFills(1.4f, 0.72f))
        assertFalse("a screenshot in a jewel-case card", artFills(4f / 3f, 1f))
    }

    @Test
    fun unknownShapesFill() {
        assertTrue(artFills(0f, 1.4f))
        assertTrue(artFills(Float.NaN, 1.4f))
    }

    private val autoSave = GameFields.AutoSave(
        slot = 0,
        savedAt = 1700.0,
        screenshotUrl = "/media/games/7/saves/0?t=1700",
        screenshotAspect = 4.0 / 3,
    )

    @Test
    fun aWideCardShowsWhereThePlayerLeftOff() {
        val g = game(7, "Metroid").copy(image = "/i", imageSmall = "/i480", autoSave = autoSave)
        assertEquals(
            CardArt("/media/games/7/saves/0?t=1700", CardArtKind.Screenshot, 4f / 3f),
            cardArt(g, wide = true),
        )
        val noShot = game(7, "Metroid").copy(
            thumb = "/t",
            autoSave = autoSave.copy(screenshotUrl = null),
        )
        assertEquals(CardArtKind.Art, cardArt(noShot, wide = true)?.kind)
        // A portrait card is box art, even for a game with an auto save.
        val box = game(7, "Metroid").copy(thumb = "/t", thumbAspect = 1.37, autoSave = autoSave)
        assertEquals(CardArt("/t", CardArtKind.Art, 1.37f), cardArt(box, wide = false))
        assertNull(cardArt(game(7, "Metroid"), wide = false))
    }

    @Test
    fun aCardPrefersItsKindOfPictureAndCarriesItsShape() {
        val both = game(1, "Metroid").copy(
            imageSmall = "/i480",
            imageAspect = 4.0 / 3,
            thumb = "/t",
            thumbAspect = 0.73,
        )
        assertEquals(CardArt("/t", CardArtKind.Art, 0.73f), cardArt(both, wide = false))
        assertEquals(CardArt("/i480", CardArtKind.Art, 4f / 3f), cardArt(both, wide = true))
        // Each falls back to the other's picture.
        assertEquals("/t", cardArt(game(1, "M").copy(thumb = "/t"), wide = true)?.path)
        assertEquals("/i", cardArt(game(1, "M").copy(imageSmall = "/i"), wide = false)?.path)
        // Not measured yet.
        assertNull(cardArt(game(1, "M").copy(thumb = "/t"), wide = false)?.aspect)
    }

    @Test
    fun aCardTakesItsArtsShapeWithinItsRange() {
        // A SNES box makes a landscape card, a NES box a portrait one, a jewel case a square one.
        assertEquals(1.37f, cardAspect(1.37f, wide = false))
        assertEquals(0.73f, cardAspect(0.73f, wide = false))
        assertEquals(1f, cardAspect(1f, wide = false))
        // Beyond the range the card stops and the art is trimmed; an unknown shape is the old card.
        assertEquals(CardShapes.Portrait.max, cardAspect(19f, wide = false))
        assertEquals(CardShapes.Portrait.min, cardAspect(0.4f, wide = false))
        assertEquals(3f / 4f, cardAspect(null, wide = false))
        assertEquals(3f / 4f, cardAspect(Float.NaN, wide = false))
        // The Continue card: a 4:3 save fills a 4:3 card; an unknown one keeps 16:9.
        assertEquals(4f / 3f, cardAspect(4f / 3f, wide = true))
        assertEquals(1f, cardAspect(0.75f, wide = true))
        assertEquals(16f / 9f, cardAspect(null, wide = true))
    }

    @Test
    fun aPictureFitsWholeInABoxOfAnotherShape() {
        assertEquals(PictureFit(1f, 1f), fitWithin(4f / 3f, 4f / 3f))
        // Bars above and below.
        assertEquals(PictureFit(1f, 0.75f), fitWithin(16f / 9f, 4f / 3f))
        // Bars at the sides.
        assertEquals(PictureFit(0.75f, 1f), fitWithin(0.75f, 1f))
        assertEquals(PictureFit(1f, 1f), fitWithin(0f, 1f))
        assertEquals(PictureFit(1f, 1f), fitWithin(Float.NaN, 1f))
    }

    @Test
    fun aSaveShotIsShownAtItsShapeElseFourByThree() {
        assertEquals(8f / 7f, shotAspect(8.0 / 7))
        assertEquals(4f / 3f, shotAspect(null))
        assertEquals(4f / 3f, shotAspect(0.0))
    }
}
