package media.sovereign.sovemu

import java.io.File
import media.sovereign.sovemu.core.DisplayFilter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class FilterDrawerTest {
    /** The reference shader as the app ships it. */
    private val asset = File("src/main/assets/display-filters.glsl")
    private val reference = asset.readText()

    /** A column-major texture matrix scaling x by [sx] and y by [sy] (negative flips). */
    private fun matrix(sx: Float, sy: Float): FloatArray {
        val shift = if (sy < 0) -sy else 0f
        return floatArrayOf(sx, 0f, 0f, 0f, 0f, sy, 0f, 0f, 0f, 0f, 1f, 0f, 0f, shift, 0f, 1f)
    }

    private fun assertGrid(expected: TextureGrid, actual: TextureGrid) {
        assertEquals(expected.width, actual.width, 0.01f)
        assertEquals(expected.height, actual.height, 0.01f)
    }

    @Test
    fun aWholeTextureIsTheFrame() {
        // A SNES frame, software-decoded and flipped.
        assertGrid(TextureGrid(256f, 224f), TextureGrid.of(matrix(1f, -1f), 256, 224))
    }

    @Test
    fun aPaddedDecoderOutputIsTheWholeTextureNotTheFrame() {
        // A hardware decoder pads 224 rows to 240; the matrix spans 224/240 of the texture.
        assertGrid(TextureGrid(256f, 240f), TextureGrid.of(matrix(1f, -224f / 240), 256, 224))
    }

    @Test
    fun aQuarterTurnSwapsTheSides() {
        // The frame's width runs along the texture's y.
        val turned = floatArrayOf(0f, 1f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 0f, 0f, 1f)
        assertGrid(TextureGrid(224f, 256f), TextureGrid.of(turned, 256, 224))
    }

    @Test
    fun chromaIsHalfTheGridRoundedUp() {
        assertGrid(TextureGrid(128f, 112f), TextureGrid(256f, 224f).chroma())
        assertGrid(TextureGrid(128f, 112f), TextureGrid(255f, 223f).chroma())
        // A size a float span left a hair off a whole number is still that number.
        assertGrid(TextureGrid(128f, 120f), TextureGrid(256.0001f, 239.9999f).chroma())
    }

    @Test
    fun theShippedShaderIsSovEmusReference() {
        // In a SovEmu checkout (this repository is its submodule): byte for byte, so any drift
        // shows here. `./gradlew :common:stream:syncShader` copies it again.
        val docs = File("../../../docs/display-filters.glsl")
        assumeTrue("not inside a SovEmu checkout", docs.isFile)
        assertArrayEquals(docs.readBytes(), asset.readBytes())
    }

    @Test
    fun eachFiltersNumberIsTheShadersOwn() {
        val defines = Regex("""^#define (\w+) (\d+)$""", RegexOption.MULTILINE)
            .findAll(reference)
            .associate { it.groupValues[1] to it.groupValues[2].toInt() }
        assertEquals(DisplayFilter.entries.associate { it.name to it.ordinal }, defines)
    }

    @Test
    fun aProgramIsTheReferenceBetweenItsInputsAndMain() {
        for (kind in Kind.entries) {
            for (filter in DisplayFilter.entries) {
                val source = FilterShaders.fragment(kind, filter, reference)
                val lines = source.lines()
                // An extension directive must come first; then the precision, then the filter.
                if (kind == Kind.Oes) {
                    assertEquals("#extension GL_OES_EGL_image_external : require", lines[0])
                } else {
                    assertFalse(source.contains("#extension"))
                }
                assertTrue(source.contains("\n#define FILTER ${filter.ordinal}\n"))
                assertTrue(source.indexOf("precision highp") < source.indexOf("#define FILTER"))
                // Its inputs and frame() before the reference, main after it.
                val ref = source.indexOf(reference)
                assertTrue("$kind $filter holds the reference as it is", ref > 0)
                for (input in listOf("uniform vec2 sourceSize;", "uniform vec2 outputSize;")) {
                    assertTrue(source.indexOf(input) in 0 until ref)
                }
                assertTrue(source.indexOf("varying vec2 uv;") in 0 until ref)
                assertTrue(source.indexOf("vec3 frame(vec2 p)") in 0 until ref)
                assertTrue(
                    source.indexOf("gl_FragColor = vec4(clamp(filtered(), 0.0, 1.0), 1.0);") >
                        ref + reference.length - 1,
                )
            }
        }
    }

    @Test
    fun eachDecoderOutputReadsItsOwnTextures() {
        val oes = FilterShaders.fragment(Kind.Oes, DisplayFilter.SHARP, reference)
        assertTrue(oes.contains("uniform samplerExternalOES tex;"))
        val rgb = FilterShaders.fragment(Kind.Rgb, DisplayFilter.SHARP, reference)
        assertTrue(rgb.contains("uniform sampler2D tex;"))
        val yuv = FilterShaders.fragment(Kind.Yuv, DisplayFilter.CRT, reference)
        for (name in listOf("y_tex", "u_tex", "v_tex", "tex_size", "chroma_size")) {
            assertTrue(name, yuv.contains(name))
        }
        // The vertex shader hands over the frame's own space, top left at (0,0).
        assertTrue(FilterShaders.VERTEX.contains("uv = vec2(in_tc.x, 1.0 - in_tc.y);"))
    }
}
